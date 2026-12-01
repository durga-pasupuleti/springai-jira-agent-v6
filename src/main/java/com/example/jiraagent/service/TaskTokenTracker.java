package com.example.jiraagent.service;

import org.springframework.ai.chat.metadata.Usage;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

public class TaskTokenTracker {

    private final StringRedisTemplate redis;
    private final String redisKey;
    private final int maxTaskTokens;

    public TaskTokenTracker(StringRedisTemplate redis, String issueKey, int maxTaskTokens) {
        this.redis = redis;
        this.redisKey = "jira:ticket:tokens:" + issueKey;
        this.maxTaskTokens = maxTaskTokens;
    }

    public int getTotalConsumed() {
        String val = redis.opsForValue().get(redisKey);
        return val == null ? 0 : Integer.parseInt(val);
    }

    public boolean canAfford(int estimatedInputTokens, int minOutputReserve) {
        return (getTotalConsumed() + estimatedInputTokens + minOutputReserve) <= maxTaskTokens;
    }

    public int recordUsage(Usage usage, int fallbackTokens) {
        int delta = (usage != null && usage.getTotalTokens() != null && usage.getTotalTokens() > 0)
            ? usage.getTotalTokens()
            : fallbackTokens;
        Long updated = redis.opsForValue().increment(redisKey, delta);
        redis.expire(redisKey, Duration.ofHours(24));
        return updated == null ? delta : updated.intValue();
    }
}
