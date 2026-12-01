package com.example.jiraagent.controller;

import com.example.jiraagent.model.WorkflowResult;
import com.example.jiraagent.service.DynamicChatClientService;
import com.example.jiraagent.service.TicketWorkflowOrchestrator;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/workflows")
public class WorkflowController {

    private final TicketWorkflowOrchestrator orchestrator;
    private final DynamicChatClientService dynamicChatClient;

    public WorkflowController(
            TicketWorkflowOrchestrator orchestrator,
            DynamicChatClientService dynamicChatClient) {
        this.orchestrator = orchestrator;
        this.dynamicChatClient = dynamicChatClient;
    }

    @PostMapping("/jira/{issueKey}")
    public WorkflowResult triggerJiraWorkflow(
            @PathVariable String issueKey,
            @RequestParam(required = false) String provider,
            @RequestParam(required = false) String model,
            @RequestHeader(value = "X-LLM-Provider", required = false) String headerProvider,
            @RequestHeader(value = "X-LLM-Model", required = false) String headerModel) {
        String resolvedProvider = (provider != null && !provider.isBlank()) ? provider : headerProvider;
        String resolvedModel = (model != null && !model.isBlank()) ? model : headerModel;
        return orchestrator.processTicket(issueKey, resolvedProvider, resolvedModel);
    }

    @GetMapping("/providers")
    public Map<String, Set<String>> activeProviders() {
        return Map.of("providers", dynamicChatClient.availableProviders());
    }
}
