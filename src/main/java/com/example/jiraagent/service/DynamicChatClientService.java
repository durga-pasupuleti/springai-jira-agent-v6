package com.example.jiraagent.service;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class DynamicChatClientService {

    private final Map<String, ChatClient> clientsByProvider;

    public DynamicChatClientService(Map<String, ChatModel> chatModels) {
        this.clientsByProvider = chatModels.entrySet().stream()
            .collect(Collectors.toMap(
                e -> e.getKey().replace("ChatModel", "").toLowerCase(),
                e -> ChatClient.builder(e.getValue()).build()
            ));
    }

    public Set<String> availableProviders() {
        return clientsByProvider.keySet();
    }

    public ChatResponse call(String provider, String modelName, String systemPrompt, String userPrompt) {
        ChatClient client = clientsByProvider.get(provider.toLowerCase());
        if (client == null) {
            throw new IllegalArgumentException("Unsupported LLM provider: " + provider + ". Available: " + clientsByProvider.keySet());
        }

        ChatOptions runtimeOptions = ChatOptions.builder()
            .model(modelName)
            .temperature(0.1)
            .build();

        return client.prompt()
            .system(systemPrompt)
            .user(userPrompt)
            .options(runtimeOptions)
            .call()
            .chatResponse();
    }
}
