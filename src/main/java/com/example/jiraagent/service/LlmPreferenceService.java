package com.example.jiraagent.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class LlmPreferenceService {

    public record UserLlmChoice(String provider, String model, boolean disableAutoEscalation) {}

    @Configuration
    @ConfigurationProperties(prefix = "agent.llm")
    public static class LlmCatalogProperties {
        private Map<String, List<String>> allowedModels = new HashMap<>();
        public Map<String, List<String>> getAllowedModels() { return allowedModels; }
        public void setAllowedModels(Map<String, List<String>> allowedModels) { this.allowedModels = allowedModels; }
    }

    private final StringRedisTemplate redis;
    private final LlmCatalogProperties catalog;
    private final String defaultProvider;
    private final String defaultModel;
    private final String escalationProvider;
    private final String escalationModel;

    public LlmPreferenceService(
            StringRedisTemplate redis,
            LlmCatalogProperties catalog,
            @Value("${agent.llm.primary-provider:ollama}") String defaultProvider,
            @Value("${agent.llm.primary-model:qwen2.5-coder:7b}") String defaultModel,
            @Value("${agent.llm.escalation-provider:openai}") String escalationProvider,
            @Value("${agent.llm.escalation-model:gpt-4o}") String escalationModel) {
        this.redis = redis;
        this.catalog = catalog;
        this.defaultProvider = defaultProvider;
        this.defaultModel = defaultModel;
        this.escalationProvider = escalationProvider;
        this.escalationModel = escalationModel;
    }

    public Map<String, List<String>> getAllowedModels() {
        return catalog.getAllowedModels();
    }

    public void saveUserPreference(String userId, String provider, String model, boolean lockChoice) {
        String normalizedProvider = provider.toLowerCase();
        String resolvedModel = (model != null && !model.isBlank()) ? model : defaultModelFor(normalizedProvider);
        validateSelection(normalizedProvider, resolvedModel);
        redis.opsForValue().set("user:llm:prefs:" + userId, normalizedProvider + "|" + resolvedModel + "|" + lockChoice);
    }

    public UserLlmChoice resolveForAttempt(
            String reqProvider,
            String reqModel,
            List<String> jiraLabels,
            String jiraUserId,
            String moduleHint,
            int attempt) {

        UserLlmChoice baseChoice = resolveBaseChoice(reqProvider, reqModel, jiraLabels, jiraUserId);

        if (!baseChoice.disableAutoEscalation()
                && (attempt > 1 || "complex".equalsIgnoreCase(moduleHint) || "security".equalsIgnoreCase(moduleHint))) {
            return new UserLlmChoice(escalationProvider, escalationModel, false);
        }
        return baseChoice;
    }

    private UserLlmChoice resolveBaseChoice(
            String reqProvider,
            String reqModel,
            List<String> jiraLabels,
            String jiraUserId) {

        // 1. Explicit API query/header parameter
        if (reqProvider != null && !reqProvider.isBlank()) {
            String p = reqProvider.toLowerCase();
            String m = (reqModel != null && !reqModel.isBlank()) ? reqModel : defaultModelFor(p);
            validateSelection(p, m);
            return new UserLlmChoice(p, m, true);
        }

        // 2. Jira ticket label override (e.g., "llm:openai" or "llm:ollama:deepseek-coder-v2")
        if (jiraLabels != null) {
            for (String label : jiraLabels) {
                if (label != null && label.toLowerCase().startsWith("llm:")) {
                    String[] parts = label.split(":", 3);
                    String p = parts[1].toLowerCase();
                    String m = (parts.length == 3 && !parts[2].isBlank()) ? parts[2] : defaultModelFor(p);
                    validateSelection(p, m);
                    return new UserLlmChoice(p, m, true);
                }
            }
        }

        // 3. Saved per-user preference in Redis
        if (jiraUserId != null && !jiraUserId.isBlank()) {
            String saved = redis.opsForValue().get("user:llm:prefs:" + jiraUserId);
            if (saved != null) {
                String[] parts = saved.split("\\|", 3);
                validateSelection(parts[0], parts[1]);
                return new UserLlmChoice(parts[0], parts[1], Boolean.parseBoolean(parts[2]));
            }
        }

        // 4. Default system preference (allows escalation)
        return new UserLlmChoice(defaultProvider, defaultModel, false);
    }

    private void validateSelection(String provider, String model) {
        List<String> models = catalog.getAllowedModels().get(provider);
        if (models == null || !models.contains(model)) {
            throw new IllegalArgumentException(
                "Model '" + model + "' is not allowed for provider '" + provider + "'. Allowed: " + catalog.getAllowedModels()
            );
        }
    }

    public String defaultModelFor(String provider) {
        List<String> models = catalog.getAllowedModels().get(provider.toLowerCase());
        if (models != null && !models.isEmpty()) {
            return models.get(0);
        }
        return "openai".equalsIgnoreCase(provider) ? escalationModel : defaultModel;
    }
}
