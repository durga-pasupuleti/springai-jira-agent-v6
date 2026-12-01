package com.example.jiraagent.service;

import com.example.jiraagent.model.SanitizedTicket;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class JiraPayloadSanitizer {

    private static final int MAX_DESC_CHARS = 2500;

    public SanitizedTicket sanitize(JsonNode issueJson) {
        String key = issueJson.path("key").asText("UNKNOWN");
        JsonNode fields = issueJson.path("fields");
        String summary = fields.path("summary").asText("").trim();
        String reporterId = fields.path("reporter").path("accountId").asText("");

        List<String> labels = new ArrayList<>();
        if (fields.path("labels").isArray()) {
            for (JsonNode lbl : fields.get("labels")) {
                labels.add(lbl.asText());
            }
        }

        String moduleHint = "default";
        for (String lbl : labels) {
            if (!lbl.toLowerCase().startsWith("llm:")) {
                moduleHint = lbl;
                break;
            }
        }
        if ("default".equals(moduleHint) && fields.path("components").isArray() && !fields.path("components").isEmpty()) {
            moduleHint = fields.path("components").get(0).path("name").asText("default");
        }

        StringBuilder rawText = new StringBuilder();
        extractAdfText(fields.path("description"), rawText);
        String cleaned = rawText.toString().replaceAll("\\n{3,}", "\\n\\n").trim();
        if (cleaned.length() > MAX_DESC_CHARS) {
            cleaned = cleaned.substring(0, MAX_DESC_CHARS) + "\n[Truncated]";
        }
        return new SanitizedTicket(key, moduleHint, summary, cleaned, labels, reporterId);
    }

    private void extractAdfText(JsonNode node, StringBuilder out) {
        if (node == null || node.isMissingNode() || node.isNull()) return;
        if (node.has("text")) {
            out.append(node.get("text").asText());
        }
        if (node.path("content").isArray()) {
            for (JsonNode child : node.get("content")) {
                extractAdfText(child, out);
            }
            String type = node.path("type").asText();
            if ("paragraph".equals(type) || "heading".equals(type) || "listItem".equals(type)) {
                out.append("\n");
            }
        }
    }
}
