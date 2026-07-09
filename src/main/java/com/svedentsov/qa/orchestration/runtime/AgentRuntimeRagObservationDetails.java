package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Детали успешного наблюдения агентской среды {@code CALL_RAG}.
 *
 * <p>Сохраняет прежний JSON-контракт наблюдения и изолирует ручную сборку
 * источников от сервиса выполнения RAG-действия.</p>
 */
record AgentRuntimeRagObservationDetails(RagAnswer answer) {

    AgentRuntimeRagObservationDetails {
        answer = snapshot(answer);
    }

    Map<String, Object> toMap() {
        List<SourceCitation> citations = answer == null ? null : answer.sourceCitations();
        Map<String, Object> details = new LinkedHashMap<>();
        int sourceCount = citations == null ? 0 : citations.size();
        details.put("sourceCount", sourceCount);
        details.put("sources", sourceDetails(citations));
        if (answer != null) {
            putText(details, "finalPrompt", answer.finalPrompt());
            putText(details, "modelName", answer.modelName());
            putIfPresent(details, "totalTokens", answer.totalTokens());
            putIfPresent(details, "durationMs", answer.durationMs());
            if (sourceCount > 0 && answer.answer() != null && !answer.answer().isBlank()) {
                details.put("terminalAnswer", true);
                details.put("terminalAnswerReason", "CALL_RAG_SUCCESS_WITH_SOURCES");
                details.put("evidenceType", "RAG_ANSWER");
            }
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private List<Map<String, Object>> sourceDetails(List<SourceCitation> citations) {
        if (citations == null || citations.isEmpty()) {
            return List.of();
        }
        return citations.stream()
                .map(this::sourceDetails)
                .toList();
    }

    private static RagAnswer snapshot(RagAnswer source) {
        if (source == null) {
            return null;
        }
        List<SourceCitation> citations = source.sourceCitations() == null
                ? null
                : source.sourceCitations().stream()
                        .map(AgentRuntimeRagObservationDetails::snapshotCitation)
                        .toList();
        return new RagAnswer(
                source.answer(),
                citations,
                source.queryFormationHistory(),
                source.finalPrompt(),
                source.trustScoreReport(),
                source.validationReport(),
                source.totalTokens(),
                source.durationMs(),
                source.modelName()
        );
    }

    private static SourceCitation snapshotCitation(SourceCitation citation) {
        if (citation == null) {
            return null;
        }
        return new SourceCitation(
                citation.sourceName(),
                citation.textSnippet(),
                AgentRuntimeImmutableMaps.copyNestedNullableValues(citation.metadata()),
                citation.chunkId(),
                citation.similarityScore()
        );
    }

    private Map<String, Object> sourceDetails(SourceCitation citation) {
        if (citation == null) {
            return Map.of();
        }
        Map<String, Object> source = new LinkedHashMap<>();
        putText(source, "sourceName", citation.sourceName());
        putText(source, "textSnippet", citation.textSnippet());
        putText(source, "chunkId", citation.chunkId());
        putIfPresent(source, "similarityScore", citation.similarityScore());
        if (citation.metadata() != null && !citation.metadata().isEmpty()) {
            source.put("metadata", AgentRuntimeRedactor.redactNullableMap(
                    AgentRuntimeImmutableMaps.copyNestedNullableValues(citation.metadata())
            ));
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(source);
    }

    private static void putText(Map<String, Object> target, String key, Object value) {
        String text = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        if (text != null && !text.isBlank()) {
            target.put(key, AgentRuntimeRedactor.redactText(text));
        }
    }

    private static void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }
}
