package com.example.jiraagent.controller;

import com.example.jiraagent.service.LlmPreferenceService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/llm")
public class UserLlmController {

    private final LlmPreferenceService preferenceService;

    public UserLlmController(LlmPreferenceService preferenceService) {
        this.preferenceService = preferenceService;
    }

    @GetMapping("/options")
    public Map<String, List<String>> getAvailableModels() {
        return preferenceService.getAllowedModels();
    }

    @PutMapping("/preferences/{userId}")
    public Map<String, Object> saveUserPreference(
            @PathVariable String userId,
            @RequestParam String provider,
            @RequestParam(required = false) String model,
            @RequestParam(defaultValue = "false") boolean lockChoice) {
        String resolvedModel = (model != null && !model.isBlank()) ? model : preferenceService.defaultModelFor(provider);
        preferenceService.saveUserPreference(userId, provider, resolvedModel, lockChoice);
        return Map.of(
            "userId", userId,
            "provider", provider.toLowerCase(),
            "model", resolvedModel,
            "lockChoice", lockChoice
        );
    }
}
