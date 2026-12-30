package com.example.demo.rag;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("rag")
public record RagProperties(
        @DefaultValue("eth2-teaching") String knowledgeBase,
        @DefaultValue("bge-m3:latest") String model,
        @DefaultValue("7907646426070047a77226ac3e684fbbe8410524f7b4a74d02837e43f2146bab") String modelDigest,
        @DefaultValue("1024") int dimensions,
        @DefaultValue("5") int topK,
        @DefaultValue("0.45") double minScore,
        @DefaultValue("10000") int maxCandidates) {
    public RagProperties {
        if (knowledgeBase == null || knowledgeBase.isBlank() || knowledgeBase.length() > 64
                || model == null || model.isBlank() || model.length() > 128
                || modelDigest == null || !modelDigest.matches("[0-9a-f]{64}")
                || dimensions < 1 || dimensions > 65536 || topK < 1 || topK > 20
                || !Double.isFinite(minScore) || minScore < -1 || minScore > 1
                || maxCandidates < topK || maxCandidates > 100000)
            throw new IllegalArgumentException("Invalid RAG search configuration");
    }
}
