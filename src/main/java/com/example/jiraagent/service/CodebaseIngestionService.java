package com.example.jiraagent.service;

import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

@Service
public class CodebaseIngestionService {

    private final VectorStore vectorStore;
    private final Path repoRoot;

    public CodebaseIngestionService(VectorStore vectorStore, @Value("${agent.workspace-repo}") String repoPath) {
        this.vectorStore = vectorStore;
        this.repoRoot = Path.of(repoPath);
    }

    public int ingestCodebase(String tag) throws IOException {
        List<Document> rawDocs = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(repoRoot)) {
            paths.filter(Files::isRegularFile)
                 .filter(p -> p.toString().endsWith(".java") || p.toString().endsWith(".yml"))
                 .filter(p -> !p.toString().contains("/target/") && !p.toString().contains("/.git/"))
                 .forEach(file -> {
                     try {
                         String relPath = repoRoot.relativize(file).toString();
                         String content = "FILE: " + relPath + "\n" + Files.readString(file);
                         rawDocs.add(new Document(content, Map.of(
                             "sourceType", "CODE",
                             "filePath", relPath,
                             "tag", tag
                         )));
                     } catch (IOException ignored) {}
                 });
        }

        TokenTextSplitter splitter = new TokenTextSplitter(500, 100, 5, 10000, true);
        List<Document> chunks = splitter.apply(rawDocs);
        List<Document> deterministicDocs = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            Document c = chunks.get(i);
            String stableKey = "CODE:" + c.getMetadata().get("filePath") + ":" + i;
            String uuid = UUID.nameUUIDFromBytes(stableKey.getBytes(StandardCharsets.UTF_8)).toString();
            deterministicDocs.add(new Document(uuid, c.getText(), c.getMetadata()));
        }
        vectorStore.add(deterministicDocs);
        return deterministicDocs.size();
    }
}
