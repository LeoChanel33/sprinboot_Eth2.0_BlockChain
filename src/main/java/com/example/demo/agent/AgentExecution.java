package com.example.demo.agent;

import java.time.Duration;
import java.util.function.BooleanSupplier;

/** Run-local state: never shared between conversations and never supplied by the model. */
public final class AgentExecution {
    private final long started = System.nanoTime();
    private final long timeoutNanos;
    private final BooleanSupplier cancelled;

    public AgentExecution(Duration timeout, BooleanSupplier cancelled) {
        this.timeoutNanos = timeout.toNanos();
        this.cancelled = cancelled;
    }

    public void checkActive() {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted())
            throw new Failure("CANCELLED", "已停止 Agent 執行。");
        if (System.nanoTime() - started >= timeoutNanos)
            throw new Failure("TIMEOUT", "Agent 執行逾時，請縮小問題範圍後重試。");
    }

    public static final class Failure extends RuntimeException {
        private final String code;
        public Failure(String code, String message) { super(message); this.code = code; }
        public Failure(String code, String message, Throwable cause) { super(message, cause); this.code = code; }
        public String code() { return code; }
    }
}
