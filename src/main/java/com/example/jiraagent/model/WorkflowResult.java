package com.example.jiraagent.model;

public record WorkflowResult(
    String issueKey,
    String status,
    String branchName,
    String llmUsed,
    int totalTokensUsed,
    String message
) {}
