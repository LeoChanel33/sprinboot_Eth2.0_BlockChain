package com.example.demo.chat;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Test stand-in for Redis's serialized compare-and-set contract; never used in production. */
class InMemoryChatMemoryStore implements ChatMemoryStore {
    private final ConcurrentHashMap<String, String> values = new ConcurrentHashMap<>();
    volatile boolean failNextReplace;
    volatile boolean failReplyWrites;
    @Override public String get(String key) { return values.get(key); }
    @Override public boolean create(String key, String value) { return values.putIfAbsent(key, value) == null; }
    @Override public boolean replace(String key, String expected, String replacement) {
        if (failReplyWrites && replacement != null && replacement.contains("\"role\":\"assistant\""))
            throw new IllegalStateException("Simulated Redis outage while saving a reply");
        if (failNextReplace) {
            failNextReplace = false;
            throw new IllegalStateException("Simulated Redis write outage");
        }
        return replacement == null ? values.remove(key, expected) : values.replace(key, expected, replacement);
    }
    @Override public Set<String> keys() { return Set.copyOf(values.keySet()); }
}
