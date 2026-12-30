package com.example.demo.chat;

import java.util.Set;

/** Serialized short-term state. Compare-and-set prevents lost updates during background flushes. */
public interface ChatMemoryStore {
    String get(String key);
    boolean create(String key, String value);
    /** A null replacement deletes the state. Missing state must never be recreated here. */
    boolean replace(String key, String expected, String replacement);
    Set<String> keys();
}
