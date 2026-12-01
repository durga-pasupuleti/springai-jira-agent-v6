package com.example.jiraagent.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.jsoup.Jsoup;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ConfluenceIngestionService {

    private final VectorStore vectorStore;
    private final RestClient confluenceClient;

    public ConfluenceIngestionService(
            VectorStore vectorStore,
            @Value("${confluence.base-url}") String baseUrl,
            @Value("${confluence.email}") String email,
            @Value("${confluence.api-token}") String token) {
        this.vectorStore = vectorStore;
        String auth = Base64.getEncoder().encodeToString((email + ":" + token).getBytes(StandardCharsets.UTF_8));
        this.confluenceClient = RestClient.builder()
            .baseUrl(baseUrl)
            .defaultHeader("Authorization", "Basic " + auth)
            .build();
    }

    public int ingestSpacePages(String spaceId, String tag) {
        JsonNode response = confluenceClient.get()
            .uri("/wiki/api/v2/spaces/{spaceId}/pages?body-format=storage&limit=50", spaceId)
            .retrieve()
            .body(JsonNode.class);

        List<Document> rawDocs = new ArrayList<>();
        if (response != null && response.path("results").isArray()) {
            for (JsonNode page : response.get("results")) {
                String pageId = page.path("id").asText();
                String title = page.path("title").asText();
                String html = page.path("body").path("storage").path("value").asText("");
                String cleanText = Jsoup.parse(html).text();

                String enriched = "CONFLUENCE DOC [" + title + "]:\n" + cleanText;
                rawDocs.add(new Document(enriched, Map.of(
                    "sourceType", "CONFLUENCE",
                    "pageId", pageId,
                    "title", title,
                    "tag", tag
                )));
            }
        }

        TokenTextSplitter splitter = new TokenTextSplitter(400, 80, 5, 10000, true);
        List<Document> chunks = splitter.apply(rawDocs);
        List<Document> deterministicDocs = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            Document c = chunks.get(i);
            String stableKey = "CONF:" + c.getMetadata().get("pageId") + ":" + i;
            String uuid = UUID.nameUUIDFromBytes(stableKey.getBytes(StandardCharsets.UTF_8)).toString();
            deterministicDocs.add(new Document(uuid, c.getText(), c.getMetadata()));
        }
        vectorStore.add(deterministicDocs);
        return deterministicDocs.size();
    }
}
