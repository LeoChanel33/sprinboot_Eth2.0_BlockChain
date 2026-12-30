package com.example.demo.chat;

import java.util.List;
import java.util.Set;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

@Component
public class RedisChatMemoryStore implements ChatMemoryStore {
    // The shared hash tag also keeps both script keys in one slot on Redis Cluster.
    static final String PREFIX = "chat:memory:{chat-memory}:";
    private static final String INDEX = PREFIX + "index";
    private static final DefaultRedisScript<Long> CREATE = new DefaultRedisScript<>("""
            if redis.call('SETNX', KEYS[1], ARGV[1]) == 0 then return 0 end
            redis.call('SADD', KEYS[2], KEYS[1])
            return 1
            """, Long.class);
    private static final DefaultRedisScript<Long> REPLACE = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then return 0 end
            if ARGV[2] == 'delete' then
                redis.call('DEL', KEYS[1])
                redis.call('SREM', KEYS[2], KEYS[1])
            else
                redis.call('SET', KEYS[1], ARGV[3])
            end
            return 1
            """, Long.class);
    private final StringRedisTemplate redis;

    public RedisChatMemoryStore(StringRedisTemplate redis) { this.redis = redis; }

    @Override public String get(String key) { return redis.opsForValue().get(key); }
    @Override public boolean create(String key, String value) {
        return Long.valueOf(1).equals(redis.execute(CREATE, List.of(key, INDEX), value));
    }
    @Override public boolean replace(String key, String expected, String replacement) {
        return Long.valueOf(1).equals(redis.execute(REPLACE, List.of(key, INDEX), expected,
                replacement == null ? "delete" : "save", replacement == null ? "" : replacement));
    }
    @Override public Set<String> keys() {
        var result = redis.opsForSet().members(INDEX);
        return result == null ? Set.of() : result;
    }
}
