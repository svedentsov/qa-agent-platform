package com.svedentsov.qa.rag.pipeline;

import com.svedentsov.qa.rag.agent.ProcessedQueries;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public record RagFlowContext(
        String originalQuery,
        List<Message> history,
        int topK,
        double similarityThreshold,
        UUID sessionId,
        List<UUID> targetFileIds,
        List<UUID> targetKnowledgeIds,
        String modelName,
        Map<String, Object> promptModel,
        String userProvidedContext,
        ProcessedQueries processedQueries,
        List<Document> explicitDocuments,
        List<Document> retrievedDocuments,
        List<Document> rerankedDocuments,
        String compressedContext,
        Prompt finalPrompt,
        RagAnswer finalAnswer
) {
    public RagFlowContext(String originalQuery, List<Message> history, int topK, double similarityThreshold, UUID sessionId, List<UUID> targetFileIds, List<UUID> targetKnowledgeIds) {
        this(originalQuery, history, topK, similarityThreshold, sessionId, targetFileIds, targetKnowledgeIds, null);
    }

    public RagFlowContext(String originalQuery, List<Message> history, int topK, double similarityThreshold, UUID sessionId, List<UUID> targetFileIds, List<UUID> targetKnowledgeIds, String modelName) {
        this(originalQuery, history, topK, similarityThreshold, sessionId,
                targetFileIds != null ? targetFileIds : List.of(),
                targetKnowledgeIds != null ? targetKnowledgeIds : List.of(),
                modelName, new ConcurrentHashMap<>(), null, null, List.of(), List.of(), List.of(), null, null, null);
    }

    public List<Document> allDocuments() {
        return Stream.concat(
                explicitDocuments.stream(),
                rerankedDocuments.stream()
        ).distinct().collect(Collectors.toList());
    }

    public RagFlowContext withUserProvidedContext(String context) {
        return new RagFlowContext(this.originalQuery, this.history, this.topK, this.similarityThreshold, this.sessionId, this.targetFileIds, this.targetKnowledgeIds, this.modelName, this.promptModel, context, this.processedQueries, this.explicitDocuments, this.retrievedDocuments, this.rerankedDocuments, this.compressedContext, this.finalPrompt, this.finalAnswer);
    }

    public RagFlowContext withProcessedQueries(ProcessedQueries queries) {
        return new RagFlowContext(this.originalQuery, this.history, this.topK, this.similarityThreshold, this.sessionId, this.targetFileIds, this.targetKnowledgeIds, this.modelName, this.promptModel, this.userProvidedContext, queries, this.explicitDocuments, this.retrievedDocuments, this.rerankedDocuments, this.compressedContext, this.finalPrompt, this.finalAnswer);
    }

    public RagFlowContext withExplicitDocuments(List<Document> explicitDocs) {
        return new RagFlowContext(this.originalQuery, this.history, this.topK, this.similarityThreshold, this.sessionId, this.targetFileIds, this.targetKnowledgeIds, this.modelName, this.promptModel, this.userProvidedContext, this.processedQueries, explicitDocs, this.retrievedDocuments, this.rerankedDocuments, this.compressedContext, this.finalPrompt, this.finalAnswer);
    }

    public RagFlowContext withRetrievedDocuments(List<Document> documents) {
        return new RagFlowContext(this.originalQuery, this.history, this.topK, this.similarityThreshold, this.sessionId, this.targetFileIds, this.targetKnowledgeIds, this.modelName, this.promptModel, this.userProvidedContext, this.processedQueries, this.explicitDocuments, documents, this.rerankedDocuments, this.compressedContext, this.finalPrompt, this.finalAnswer);
    }

    public RagFlowContext withRerankedDocuments(List<Document> documents) {
        return new RagFlowContext(this.originalQuery, this.history, this.topK, this.similarityThreshold, this.sessionId, this.targetFileIds, this.targetKnowledgeIds, this.modelName, this.promptModel, this.userProvidedContext, this.processedQueries, this.explicitDocuments, this.retrievedDocuments, documents, this.compressedContext, this.finalPrompt, this.finalAnswer);
    }

    public RagFlowContext withCompressedContext(String compressedContext) {
        return new RagFlowContext(this.originalQuery, this.history, this.topK, this.similarityThreshold, this.sessionId, this.targetFileIds, this.targetKnowledgeIds, this.modelName, this.promptModel, this.userProvidedContext, this.processedQueries, this.explicitDocuments, this.retrievedDocuments, this.rerankedDocuments, compressedContext, this.finalPrompt, this.finalAnswer);
    }

    public RagFlowContext withFinalPrompt(Prompt prompt) {
        return new RagFlowContext(this.originalQuery, this.history, this.topK, this.similarityThreshold, this.sessionId, this.targetFileIds, this.targetKnowledgeIds, this.modelName, this.promptModel, this.userProvidedContext, this.processedQueries, this.explicitDocuments, this.retrievedDocuments, this.rerankedDocuments, this.compressedContext, prompt, this.finalAnswer);
    }

    public RagFlowContext withFinalAnswer(RagAnswer answer) {
        return new RagFlowContext(this.originalQuery, this.history, this.topK, this.similarityThreshold, this.sessionId, this.targetFileIds, this.targetKnowledgeIds, this.modelName, this.promptModel, this.userProvidedContext, this.processedQueries, this.explicitDocuments, this.retrievedDocuments, this.rerankedDocuments, this.compressedContext, this.finalPrompt, answer);
    }
}
