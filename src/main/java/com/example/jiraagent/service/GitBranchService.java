package com.example.jiraagent.service;

import com.example.jiraagent.model.AgentDecision;
import com.example.jiraagent.model.CodeChange;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

@Service
public class GitBranchService {

    private final RestClient github;
    private final String owner;
    private final String repo;
    private final String baseBranch;

    public GitBranchService(
            @Value("${github.api-url}") String apiUrl,
            @Value("${github.token}") String token,
            @Value("${github.owner}") String owner,
            @Value("${github.repo}") String repo,
            @Value("${github.base-branch:main}") String baseBranch) {
        this.owner = owner;
        this.repo = repo;
        this.baseBranch = baseBranch;
        this.github = RestClient.builder()
            .baseUrl(apiUrl)
            .defaultHeader("Authorization", "Bearer " + token)
            .defaultHeader("Accept", "application/vnd.github+json")
            .build();
    }

    public String createBranchAndCommit(String issueKey, AgentDecision decision) {
        String cleanSuffix = decision.branchSuffix().toLowerCase().replaceAll("[^a-z0-9-]", "-");
        String branchName = "feature/" + issueKey.toLowerCase() + "-" + cleanSuffix;

        JsonNode ref = github.get()
            .uri("/repos/{owner}/{repo}/git/ref/heads/{base}", owner, repo, baseBranch)
            .retrieve()
            .body(JsonNode.class);
        String baseSha = ref.path("object").path("sha").asText();

        github.post()
            .uri("/repos/{owner}/{repo}/git/refs", owner, repo)
            .contentType(MediaType.APPLICATION_JSON)
            .body(Map.of("ref", "refs/heads/" + branchName, "sha", baseSha))
            .retrieve()
            .toBodilessEntity();

        for (CodeChange change : decision.changes()) {
            String encoded = Base64.getEncoder().encodeToString(change.content().getBytes(StandardCharsets.UTF_8));
            github.put()
                .uri("/repos/{owner}/{repo}/contents/{path}", owner, repo, change.filePath())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of(
                    "message", issueKey + ": update " + change.filePath(),
                    "content", encoded,
                    "branch", branchName
                ))
                .retrieve()
                .toBodilessEntity();
        }
        return branchName;
    }
}
