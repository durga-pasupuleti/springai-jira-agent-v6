package com.example.jiraagent.service;

import com.example.jiraagent.model.SanitizedTicket;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

@Service
public class JiraClientService {

    private final RestClient jiraClient;
    private final JiraPayloadSanitizer sanitizer;

    private static final Map<String, String> ROLE_TO_ACCOUNT_ID = Map.of(
        "backend", "712020:example-backend-id",
        "payments", "712020:example-payments-id",
        "default", "712020:example-lead-id"
    );

    public JiraClientService(
            JiraPayloadSanitizer sanitizer,
            @Value("${jira.base-url}") String baseUrl,
            @Value("${jira.email}") String email,
            @Value("${jira.api-token}") String token) {
        this.sanitizer = sanitizer;
        String auth = Base64.getEncoder().encodeToString((email + ":" + token).getBytes(StandardCharsets.UTF_8));
        this.jiraClient = RestClient.builder()
            .baseUrl(baseUrl)
            .defaultHeader("Authorization", "Basic " + auth)
            .build();
    }

    public SanitizedTicket fetchAndSanitize(String issueKey) {
        JsonNode issue = jiraClient.get()
            .uri("/rest/api/3/issue/{key}?fields=summary,description,components,labels,reporter", issueKey)
            .retrieve()
            .body(JsonNode.class);
        return sanitizer.sanitize(issue);
    }

    public void assignAndComment(String issueKey, String role, String message) {
        String accountId = ROLE_TO_ACCOUNT_ID.getOrDefault(role.toLowerCase(), ROLE_TO_ACCOUNT_ID.get("default"));
        jiraClient.put()
            .uri("/rest/api/3/issue/{key}/assignee", issueKey)
            .contentType(MediaType.APPLICATION_JSON)
            .body(Map.of("accountId", accountId))
            .retrieve()
            .toBodilessEntity();
        comment(issueKey, message);
    }

    public void comment(String issueKey, String text) {
        Map<String, Object> adfBody = Map.of(
            "body", Map.of(
                "type", "doc",
                "version", 1,
                "content", new Object[]{
                    Map.of("type", "paragraph", "content", new Object[]{
                        Map.of("type", "text", "text", text)
                    })
                }
            )
        );
        jiraClient.post()
            .uri("/rest/api/3/issue/{key}/comment", issueKey)
            .contentType(MediaType.APPLICATION_JSON)
            .body(adfBody)
            .retrieve()
            .toBodilessEntity();
    }
}
