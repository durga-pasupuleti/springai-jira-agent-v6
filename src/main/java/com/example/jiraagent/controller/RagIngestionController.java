package com.example.jiraagent.controller;

import com.example.jiraagent.service.CodebaseIngestionService;
import com.example.jiraagent.service.ConfluenceIngestionService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/rag")
public class RagIngestionController {

    private final CodebaseIngestionService codebaseService;
    private final ConfluenceIngestionService confluenceService;

    public RagIngestionController(
            CodebaseIngestionService codebaseService,
            ConfluenceIngestionService confluenceService) {
        this.codebaseService = codebaseService;
        this.confluenceService = confluenceService;
    }

    @PostMapping("/ingest/code")
    public Map<String, Object> ingestCode(@RequestParam(defaultValue = "default") String tag) throws IOException {
        int chunks = codebaseService.ingestCodebase(tag);
        return Map.of("source", "CODE", "tag", tag, "chunksIndexed", chunks);
    }

    @PostMapping("/ingest/confluence")
    public Map<String, Object> ingestConfluence(@RequestParam String spaceId, @RequestParam String tag) {
        int chunks = confluenceService.ingestSpacePages(spaceId, tag);
        return Map.of("source", "CONFLUENCE", "spaceId", spaceId, "tag", tag, "chunksIndexed", chunks);
    }
}
