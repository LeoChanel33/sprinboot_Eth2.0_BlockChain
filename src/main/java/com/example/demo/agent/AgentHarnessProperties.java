package com.example.demo.agent;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("agent.harness")
public record AgentHarnessProperties(
        @DefaultValue("65536") int maxResponseBytes,
        @DefaultValue("1024") int numPredict,
        @DefaultValue("45s") Duration runTimeout,
        @DefaultValue("30s") Duration modelTimeout) {
    public AgentHarnessProperties {
        if (maxResponseBytes < 1024 || maxResponseBytes > 1000000
                || numPredict < 1 || numPredict > 8192
                || runTimeout == null || runTimeout.toMillis() < 1
                || runTimeout.compareTo(Duration.ofSeconds(120)) > 0
                || modelTimeout == null || modelTimeout.toMillis() < 1
                || modelTimeout.compareTo(runTimeout) > 0)
            throw new IllegalArgumentException("Invalid agent.harness execution limits");
    }
}
