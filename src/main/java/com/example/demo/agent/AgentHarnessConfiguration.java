package com.example.demo.agent;

import com.example.demo.rag.RagSearch;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "agent.harness.enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(AgentHarnessProperties.class)
public class AgentHarnessConfiguration {
    @Bean
    AgentApiCatalog agentApiCatalog() { return new AgentApiCatalog(); }

    @Bean
    @ConditionalOnMissingBean(AgentModel.class)
    AgentModel agentModel(ObjectMapper json, AgentHarnessProperties limits,
            @Value("${chat.ollama-url:http://localhost:11434}") String url,
            @Value("${chat.model:hf.co/prism-ml/Bonsai-27B-gguf:Q1_0}") String model) {
        return new OllamaAgentModel(json, url, model, limits);
    }

    @Bean
    AgentHarness agentHarness(AgentModel model, AgentApiCatalog catalog, ObjectMapper json, AgentHarnessProperties limits,
            ObjectProvider<RagSearch> rag) {
        return new AgentHarness(model, catalog, json, limits, rag.getIfAvailable());
    }
}
