package com.example.jiraagent.model;

import java.util.List;

public record SanitizedTicket(
    String key,
    String moduleHint,
    String summary,
    String cleanDescription,
    List<String> labels,
    String reporterAccountId
) {
    public String toCompactPrompt() {
        return """
            ID: %s
            TAG: %s
            TITLE: %s
            TASK:
            %s
            """.formatted(key, moduleHint, summary, cleanDescription).trim();
    }
}
