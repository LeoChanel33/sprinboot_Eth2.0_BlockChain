package com.example.demo.chat;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import static org.junit.jupiter.api.Assertions.*;

/** Run against Docker Redis with -Dredis.integration=true. Uses database 15; never FLUSHDB. */
@EnabledIfSystemProperty(named = "redis.integration", matches = "true")
class RedisChatMemoryStoreTest {
    LettuceConnectionFactory factory;
    StringRedisTemplate redis;
    ChatMemoryStore store;
    final java.util.Set<String> created = new java.util.HashSet<>();

    @BeforeEach void connect() {
        factory = new LettuceConnectionFactory("127.0.0.1", Integer.getInteger("redis.test.port", 6379));
        factory.setDatabase(15);
        factory.afterPropertiesSet();
        redis = new StringRedisTemplate(factory);
        var delegate = new RedisChatMemoryStore(redis);
        store = new ChatMemoryStore() {
            public String get(String key) { return delegate.get(key); }
            public boolean create(String key, String value) {
                created.add(key);
                return delegate.create(key, value);
            }
            public boolean replace(String key, String expected, String replacement) {
                return delegate.replace(key, expected, replacement);
            }
            public java.util.Set<String> keys() {
                return delegate.keys().stream().filter(created::contains).collect(java.util.stream.Collectors.toSet());
            }
        };
    }
    @AfterEach void close() {
        try {
            for (String key : created) {
                String value = store.get(key);
                if (value != null) assertTrue(store.replace(key, value, null));
            }
        } finally { factory.destroy(); }
    }

    @Test void buffersInRealRedisAndRecoversAfterDatabaseFailureAndServiceRestart() {
        var fixture = new ChatMemoryServiceTest();
        var memory = new ChatMemoryService(fixture.db, new DataSourceTransactionManager(fixture.source),
                fixture.json, true, store, 1800000);
        var client = new ChatMemoryServiceTest.Client();
        memory.open(client.session, fixture.open("redis-" + UUID.randomUUID(), "a"));
        memory.begin(client.session, "請記住我偏好簡短回答");
        memory.finish(client.session, "好的", "COMPLETE");
        String key = store.keys().iterator().next();
        assertTrue(store.get(key).contains("偏好簡短回答"));
        assertEquals(-1L, redis.getExpire(key));
        assertEquals(0, fixture.count("chat_memory_message"));
        assertTrue(client.attributes.values().stream().allMatch(String.class::isInstance));

        fixture.db.execute("ALTER TABLE chat_memory_message RENAME TO offline_messages");
        assertThrows(RuntimeException.class, () -> memory.logout(client.session));
        assertNotNull(store.get(key));
        fixture.db.execute("ALTER TABLE offline_messages RENAME TO chat_memory_message");

        var restarted = new ChatMemoryService(fixture.db, new DataSourceTransactionManager(fixture.source),
                fixture.json, true, store, 1800000);
        restarted.flushAll();
        restarted.flushAll();
        assertEquals(2, fixture.count("chat_memory_message"));
        assertEquals(3, restarted.prompt(client.session, "繼續").size());
        restarted.logout(client.session);
        assertNull(store.get(key));
        assertFalse(store.keys().contains(key));
        assertTrue(client.attributes.isEmpty());
    }

    @Test void atomicCompareAndSetPreservesConcurrentUpdatesAndRejectsStaleDeletes() throws Exception {
        String key = RedisChatMemoryStore.PREFIX + "test-" + UUID.randomUUID();
        assertTrue(store.create(key, "0"));
        assertFalse(store.create(key, "overwrite"));
        var workers = Executors.newFixedThreadPool(4);
        try {
            var tasks = workers.invokeAll(List.of(
                    () -> increment(key), () -> increment(key), () -> increment(key), () -> increment(key)));
            for (var task : tasks) task.get(10, TimeUnit.SECONDS);
        } finally { workers.shutdownNow(); }
        assertEquals("160", store.get(key));
        assertFalse(store.replace(key, "0", null));
        assertTrue(store.replace(key, "160", null));
        assertFalse(store.replace(key, "160", "resurrected"));
        assertNull(store.get(key));
    }

    @Test void springSchedulerWritesBackWithoutLogoutOrManualFlush() throws Exception {
        var fixture = new ChatMemoryServiceTest();
        var memory = new ChatMemoryService(fixture.db, new DataSourceTransactionManager(fixture.source),
                fixture.json, true, store, 1800000);
        var client = new ChatMemoryServiceTest.Client();
        memory.open(client.session, fixture.open("scheduler-" + UUID.randomUUID(), "a"));
        memory.begin(client.session, "排程寫回問題");
        memory.finish(client.session, "排程寫回回答", "COMPLETE");
        assertEquals(0, fixture.count("chat_memory_message"));
        try (var context = new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource(
                    "test", java.util.Map.of("chat.memory.flush-interval-ms", "20")));
            context.register(ChatMemorySchedulingConfiguration.class);
            context.registerBean(ChatMemoryService.class, () -> memory);
            context.refresh();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (fixture.count("chat_memory_message") < 2 && System.nanoTime() < deadline) Thread.sleep(20);
            assertEquals(2, fixture.count("chat_memory_message"));
        }
        memory.logout(client.session);
    }
    private Void increment(String key) {
        for (int i = 0; i < 40; i++) {
            boolean updated = false;
            while (!updated) {
                String previous = store.get(key);
                updated = store.replace(key, previous, Integer.toString(Integer.parseInt(previous) + 1));
            }
        }
        return null;
    }
}
