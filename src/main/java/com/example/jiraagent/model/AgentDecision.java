package com.example.jiraagent.model;

import java.util.List;

public record AgentDecision(
    String branchSuffix,
    String targetModule,
    String assigneeRole,
    String implementationPlan,
    List<CodeChange> changes
) {}
