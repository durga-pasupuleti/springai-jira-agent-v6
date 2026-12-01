package com.example.jiraagent.service;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class TokenBudgetService {

    private final Encoding encoding = Encodings.newDefaultEncodingRegistry().getEncoding(EncodingType.O200K_BASE);
    private final int maxPerPrompt;
    private final int safetyBuffer;
    private final double codeRagRatio;

    public TokenBudgetService(
            @Value("${agent.tokens.max-per-prompt:6000}") int maxPerPrompt,
            @Value("${agent.tokens.safety-buffer:400}") int safetyBuffer,
            @Value("${agent.tokens.code-rag-ratio:0.60}") double codeRagRatio) {
        this.maxPerPrompt = maxPerPrompt;
        this.safetyBuffer = safetyBuffer;
        this.codeRagRatio = codeRagRatio;
    }

    public int countTokens(String text) {
        return (text == null || text.isBlank()) ? 0 : encoding.countTokens(text);
    }

    public int availableRagTokens(int basePromptTokens) {
        return maxPerPrompt - basePromptTokens - safetyBuffer;
    }

    public String packSplitContext(List<Document> codeDocs, List<Document> confluenceDocs, int totalRagBudget) {
        if (totalRagBudget <= 0) return "";
        int codeBudget = (int) (totalRagBudget * codeRagRatio);
        int docBudget = totalRagBudget - codeBudget;

        StringBuilder sb = new StringBuilder();
        int usedCode = appendWithinBudget(sb, "CODEBASE CONTEXT:", codeDocs, codeBudget);
        int remainingDocBudget = docBudget + Math.max(0, codeBudget - usedCode);
        appendWithinBudget(sb, "CONFLUENCE DOCS:", confluenceDocs, remainingDocBudget);
        return sb.toString().trim();
    }

    private int appendWithinBudget(StringBuilder sb, String header, List<Document> docs, int budget) {
        if (docs == null || docs.isEmpty() || budget <= 50) return 0;
        int used = countTokens(header + "\n");
        boolean addedHeader = false;

        for (Document doc : docs) {
            String chunk = doc.getText() + "\n---\n";
            int tokens = countTokens(chunk);
            if (used + tokens > budget) continue;
            if (!addedHeader) {
                sb.append(header).append("\n");
                addedHeader = true;
            }
            sb.append(chunk);
            used += tokens;
        }
        if (addedHeader) sb.append("\n");
        return addedHeader ? used : 0;
    }
}
