package com.example.jiraagent.service;

import com.example.jiraagent.model.CodeChange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

@Service
public class CodeValidationService {

    public record ValidationResult(boolean passed, String compactErrorLog) {}

    private final Path baseRepo;
    private final int timeoutMinutes;

    public CodeValidationService(
            @Value("${agent.workspace-repo}") String baseRepo,
            @Value("${agent.validation.timeout-minutes:3}") int timeoutMinutes) {
        this.baseRepo = Path.of(baseRepo);
        this.timeoutMinutes = timeoutMinutes;
    }

    public ValidationResult validateChanges(String issueKey, List<CodeChange> changes) {
        Path workDir = Path.of("/tmp/workspaces", issueKey + "-" + UUID.randomUUID());
        try {
            Files.createDirectories(workDir.getParent());
            runCommand(baseRepo, "git", "worktree", "add", "--detach", workDir.toString(), "HEAD");

            for (CodeChange change : changes) {
                Path target = workDir.resolve(change.filePath()).normalize();
                if (!target.startsWith(workDir)) {
                    throw new SecurityException("Blocked path traversal: " + change.filePath());
                }
                Files.createDirectories(target.getParent());
                Files.writeString(target, change.content(), StandardCharsets.UTF_8);
            }

            ProcessBuilder pb = new ProcessBuilder("mvn", "test", "-B", "-DtrimStackTrace=true")
                .directory(workDir.toFile())
                .redirectErrorStream(true);
            pb.environment().keySet().removeIf(k -> k.contains("TOKEN") || k.contains("KEY") || k.contains("PASS"));

            Process process = pb.start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            boolean finished = process.waitFor(timeoutMinutes, TimeUnit.MINUTES);

            if (!finished) {
                process.destroyForcibly();
                return new ValidationResult(false, "Maven test timed out after " + timeoutMinutes + "m.");
            }
            if (process.exitValue() == 0) {
                return new ValidationResult(true, "");
            }
            return new ValidationResult(false, extractFailureSummary(output));
        } catch (Exception e) {
            return new ValidationResult(false, "Validation error: " + e.getMessage());
        } finally {
            cleanupWorktree(workDir);
        }
    }

    private String extractFailureSummary(String raw) {
        int idx = raw.indexOf("[ERROR]");
        String sub = idx != -1 ? raw.substring(idx) : raw;
        return sub.length() > 1500 ? sub.substring(sub.length() - 1500) : sub;
    }

    private void cleanupWorktree(Path workDir) {
        try {
            runCommand(baseRepo, "git", "worktree", "remove", "--force", workDir.toString());
            if (Files.exists(workDir)) {
                try (Stream<Path> walk = Files.walk(workDir)) {
                    walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
                }
            }
        } catch (Exception ignored) {}
    }

    private void runCommand(Path dir, String... cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        p.waitFor(1, TimeUnit.MINUTES);
    }
}
