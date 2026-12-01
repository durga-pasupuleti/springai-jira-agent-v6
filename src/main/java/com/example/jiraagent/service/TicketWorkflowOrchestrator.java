package com.example.jiraagent.service;

import com.example.jiraagent.model.AgentDecision;
import com.example.jiraagent.model.SanitizedTicket;
import com.example.jiraagent.model.WorkflowResult;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Set;

@Service
public class TicketWorkflowOrchestrator {

    private static final String SYSTEM_PROMPT = """
        You are a senior Java/Spring Boot engineer.
        Use the Jira task, codebase context, and Confluence documentation to produce valid code changes.
        Output complete file contents for modified or newly created files.
        Ensure all changes compile and pass existing JUnit tests.
        """;

    private final DynamicChatClientService dynamicChatClient;
    private final LlmPreferenceService llmPreferenceService;
    private final VectorStore vectorStore;
    private final JiraClientService jiraClient;
    private final TokenBudgetService tokenBudget;
    private final CodeValidationService validationService;
    private final GitBranchService gitBranchService;
    private final DistributedLockService lockService;
    private final StringRedisTemplate redis;
    private final int maxAttempts;
    private final int maxPerTask;
    private final int minOutputReserve;

    public TicketWorkflowOrchestrator(
            DynamicChatClientService dynamicChatClient,
            LlmPreferenceService llmPreferenceService,
            VectorStore vectorStore,
            JiraClientService jiraClient,
            TokenBudgetService tokenBudget,
            CodeValidationService validationService,
            GitBranchService gitBranchService,
            DistributedLockService lockService,
            StringRedisTemplate redis,
            @Value("${agent.validation.max-attempts:2}") int maxAttempts,
            @Value("${agent.tokens.max-per-task:10000}") int maxPerTask,
            @Value("${agent.tokens.min-output-reserve:800}") int minOutputReserve) {
        this.dynamicChatClient = dynamicChatClient;
        this.llmPreferenceService = llmPreferenceService;
        this.vectorStore = vectorStore;
        this.jiraClient = jiraClient;
        this.tokenBudget = tokenBudget;
        this.validationService = validationService;
        this.gitBranchService = gitBranchService;
        this.lockService = lockService;
        this.redis = redis;
        this.maxAttempts = maxAttempts;
        this.maxPerTask = maxPerTask;
        this.minOutputReserve = minOutputReserve;
    }

    public WorkflowResult processTicket(String issueKey, String requestedProvider, String requestedModel) {
        if (!lockService.tryLockTicket(issueKey, Duration.ofMinutes(15))) {
            return new WorkflowResult(issueKey, "SKIPPED_DUPLICATE", null, null, 0, "Ticket already locked by another pod.");
        }

        TaskTokenTracker tracker = new TaskTokenTracker(redis, issueKey, maxPerTask);
        String lockedModule = null;
        String activeLlmLabel = "none";

        try {
            SanitizedTicket ticket = jiraClient.fetchAndSanitize(issueKey);
            int baseTokens = tokenBudget.countTokens(SYSTEM_PROMPT + ticket.toCompactPrompt());
            int availableRag = tokenBudget.availableRagTokens(baseTokens);

            if (availableRag <= 0) {
                jiraClient.comment(issueKey, "Aborted: Sanitized ticket exceeded single-prompt token ceiling.");
                return new WorkflowResult(issueKey, "ABORTED_TOKEN_LIMIT", null, activeLlmLabel, tracker.getTotalConsumed(), "Base ticket too large.");
            }

            FilterExpressionBuilder b = new FilterExpressionBuilder();
            String queryText = ticket.summary() + " " + ticket.cleanDescription();

            List<Document> codeDocs = vectorStore.similaritySearch(
                SearchRequest.builder()
                    .query(queryText)
                    .topK(4)
                    .filterExpression(b.eq("sourceType", "CODE").build())
                    .build()
            );

            List<Document> confluenceDocs = vectorStore.similaritySearch(
                SearchRequest.builder()
                    .query(queryText)
                    .topK(3)
                    .filterExpression(b.and(
                        b.eq("sourceType", "CONFLUENCE"),
                        b.eq("tag", ticket.moduleHint())
                    ).build())
                    .build()
            );

            String ragContext = tokenBudget.packSplitContext(codeDocs, confluenceDocs, availableRag);
            var converter = new BeanOutputConverter<>(AgentDecision.class);
            String errorContext = "";

            for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                LlmPreferenceService.UserLlmChoice choice = llmPreferenceService.resolveForAttempt(
                    requestedProvider,
                    requestedModel,
                    ticket.labels(),
                    ticket.reporterAccountId(),
                    ticket.moduleHint(),
                    attempt
                );
                activeLlmLabel = choice.provider() + ":" + choice.model();

                String userPrompt = buildPrompt(ticket, ragContext, errorContext) + "\n\n" + converter.getFormat();
                int estInput = tokenBudget.countTokens(SYSTEM_PROMPT + userPrompt);

                if (!tracker.canAfford(estInput, minOutputReserve)) {
                    int used = tracker.getTotalConsumed();
                    jiraClient.comment(issueKey, "Aborted: Cumulative task token limit (" + used + "/" + maxPerTask + ") reached before attempt " + attempt);
                    return new WorkflowResult(issueKey, "ABORTED_TASK_TOKEN_LIMIT", null, activeLlmLabel, used, "Cumulative token budget exceeded.");
                }

                ChatResponse response = dynamicChatClient.call(choice.provider(), choice.model(), SYSTEM_PROMPT, userPrompt);

                String rawJson = response.getResult().getOutput().getText();
                int totalUsed = tracker.recordUsage(
                    response.getMetadata().getUsage(),
                    estInput + tokenBudget.countTokens(rawJson)
                );

                if (totalUsed > maxPerTask) {
                    jiraClient.comment(issueKey, "Aborted: Task exceeded " + maxPerTask + " token limit (" + totalUsed + " used).");
                    return new WorkflowResult(issueKey, "ABORTED_TASK_TOKEN_LIMIT", null, activeLlmLabel, totalUsed, "Post-call token ceiling exceeded.");
                }

                AgentDecision decision = converter.convert(rawJson);

                if (lockedModule == null) {
                    lockedModule = decision.targetModule();
                    if (!lockService.tryLockModule(lockedModule, Duration.ofMinutes(10))) {
                        return new WorkflowResult(issueKey, "MODULE_BUSY", null, activeLlmLabel, totalUsed, "Module locked by parallel ticket: " + lockedModule);
                    }
                }

                CodeValidationService.ValidationResult val = validationService.validateChanges(issueKey, decision.changes());
                if (val.passed()) {
                    String branch = gitBranchService.createBranchAndCommit(issueKey, decision);
                    Set<String> parallelBranches = lockService.registerActiveBranch(lockedModule, branch);
                    String conflictNote = parallelBranches.isEmpty() ? "" : "\nWarning: Active parallel branches in module: " + parallelBranches;

                    jiraClient.assignAndComment(
                        issueKey,
                        decision.assigneeRole(),
                        "Validated & pushed branch `" + branch + "` via `" + activeLlmLabel + "` (Tokens used: " + totalUsed + "/" + maxPerTask + ")." + conflictNote
                    );
                    return new WorkflowResult(issueKey, "COMPLETED", branch, activeLlmLabel, totalUsed, "Success");
                }

                errorContext = "PREVIOUS ATTEMPT FAILED MAVEN TESTS:\n" + val.compactErrorLog();
            }

            int finalTokens = tracker.getTotalConsumed();
            jiraClient.comment(issueKey, "Validation failed after " + maxAttempts + " attempts using `" + activeLlmLabel + "` (Tokens used: " + finalTokens + "):\n" + errorContext);
            return new WorkflowResult(issueKey, "VALIDATION_FAILED", null, activeLlmLabel, finalTokens, "Tests failed.");
        } finally {
            if (lockedModule != null) lockService.releaseModuleLock(lockedModule);
            lockService.releaseTicketLock(issueKey);
        }
    }

    private String buildPrompt(SanitizedTicket ticket, String ragContext, String errorContext) {
        StringBuilder sb = new StringBuilder(ticket.toCompactPrompt()).append("\n\n");
        if (!ragContext.isBlank()) sb.append(ragContext).append("\n\n");
        if (!errorContext.isBlank()) sb.append(errorContext).append("\n");
        return sb.toString().trim();
    }
}
