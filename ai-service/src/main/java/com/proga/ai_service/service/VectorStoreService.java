package com.proga.ai_service.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;

/**
 * Lightweight no-op vector store facade.
 * PROGA uses direct in-memory RAG samples (12 benchmark templates) + PostgreSQL AiKnowledgeSample
 * + direct full-text Tika extraction into Gemini's large context window, avoiding PgVector/embedding latency.
 */
@Slf4j
@Service
public class VectorStoreService {

    public List<Document> searchSimilarDocuments(String query, int topK) {
        return Collections.emptyList();
    }

    public void ingestDocuments(List<Document> documents) {
        // Intentionally no-op: documents are passed directly to Gemini without blocking embedding API calls
    }
}
