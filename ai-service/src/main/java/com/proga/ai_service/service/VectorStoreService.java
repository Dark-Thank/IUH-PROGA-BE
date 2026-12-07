package com.proga.ai_service.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Service
@RequiredArgsConstructor
public class VectorStoreService {

    @Autowired(required = false)
    private VectorStore vectorStore;

    // Circuit breaker: avoid wasting 10-15s retrying broken embedding/pgvector calls on every request
    private final AtomicBoolean vectorStoreHealthy = new AtomicBoolean(true);

    /**
     * Perform Similarity Search over PgVector Store (non-blocking circuit-breaker protected)
     */
    public List<Document> searchSimilarDocuments(String query, int topK) {
        if (vectorStore == null || !vectorStoreHealthy.get()) {
            return Collections.emptyList();
        }
        try {
            String safeQuery = query != null && query.length() > 1500 ? query.substring(0, 1500) : query;
            return vectorStore.similaritySearch(
                    SearchRequest.builder()
                            .query(safeQuery)
                            .topK(topK)
                            .similarityThreshold(0.65)
                            .build());
        } catch (Exception e) {
            log.warn("PgVector similarity search unavailable (disabling for subsequent fast calls): {}", e.getMessage());
            vectorStoreHealthy.set(false);
            return Collections.emptyList();
        }
    }

    /**
     * Add Document chunks to PgVector Store asynchronously so uploads never hang
     */
    public void ingestDocuments(List<Document> documents) {
        if (vectorStore == null || !vectorStoreHealthy.get() || documents == null || documents.isEmpty()) {
            return;
        }
        CompletableFuture.runAsync(() -> {
            try {
                vectorStore.add(documents);
                log.info("Successfully ingested {} document chunks into PgVector Store.", documents.size());
            } catch (Exception e) {
                log.warn("PgVector async ingestion failed (disabling vector store to prevent latency): {}", e.getMessage());
                vectorStoreHealthy.set(false);
            }
        });
    }
}
