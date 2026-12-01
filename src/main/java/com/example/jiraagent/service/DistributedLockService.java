package com.example.jiraagent.service;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class DistributedLockService {

    private static final String UNLOCK_LUA =
        "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end";

    private final StringRedisTemplate redis;
    private final String podId = UUID.randomUUID().toString();

    public DistributedLockService(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public boolean tryLockTicket(String issueKey, Duration ttl) {
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent("jira:ticket:lock:" + issueKey, podId, ttl));
    }

    public void releaseTicketLock(String issueKey) {
        redis.execute(new DefaultRedisScript<>(UNLOCK_LUA, Long.class), List.of("jira:ticket:lock:" + issueKey), podId);
    }

    public boolean tryLockModule(String module, Duration ttl) {
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent("repo:module:lock:" + module, podId, ttl));
    }

    public void releaseModuleLock(String module) {
        redis.execute(new DefaultRedisScript<>(UNLOCK_LUA, Long.class), List.of("repo:module:lock:" + module), podId);
    }

    public Set<String> registerActiveBranch(String module, String branchName) {
        String key = "repo:module:active-branches:" + module;
        Set<String> existing = redis.opsForSet().members(key);
        redis.opsForSet().add(key, branchName);
        redis.expire(key, Duration.ofDays(7));
        return existing == null ? Set.of() : existing;
    }
}
