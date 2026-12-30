package com.example.demo.rag;

import com.example.demo.agent.AgentExecution;
import java.util.List;

/** Read-only search of a server-selected knowledge base; callers cannot select another scope. */
public interface RagSearch {
    record Source(String documentId, String chunkId, String sourceKey, String title, int version,
            String content, String sourceUri, List<String> sourceUrls, double score) { }
    List<Source> search(String question, AgentExecution execution);
}
