package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.FailureDiagnosticsResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class FailureDiagnosticsRootCauseService {

    private static final BigDecimal LOW_SIMILARITY = new BigDecimal("0.50");

    public FailureDiagnosticsResponse.RootCauseDto buildRootCause(
            FailureDiagnosticsResponse.FailureReasonDto failureReason,
            RunInspectorResponse inspector
    ) {
        List<FailureDiagnosticsResponse.RetrievedDocumentDto> documents = retrievedDocuments(inspector);
        List<FailureDiagnosticsResponse.RootCauseFactorDto> factors = new ArrayList<>();
        addCategoryFactor(factors, failureReason);
        addDocumentFactors(factors, documents);
        addMissingSignalFactors(factors, inspector);
        addTriggeredCheckFactors(factors, inspector);
        addToolFailureFactors(factors, inspector);

        String likelyRootCause = likelyRootCause(failureReason, documents, factors);
        String confidence = confidence(documents, factors);
        return FailureDiagnosticsResponse.RootCauseDto.builder()
                .likelyRootCause(likelyRootCause)
                .confidence(confidence)
                .contributingFactors(factors)
                .retrievedDocuments(documents)
                .recommendations(recommendations(failureReason, inspector, documents))
                .build();
    }

    private void addCategoryFactor(
            List<FailureDiagnosticsResponse.RootCauseFactorDto> factors,
            FailureDiagnosticsResponse.FailureReasonDto reason
    ) {
        if (reason == null || !hasText(reason.category())) {
            return;
        }
        factors.add(FailureDiagnosticsResponse.RootCauseFactorDto.builder()
                .code("failure_category")
                .label("Категория падения: " + reason.category())
                .evidence(firstNonBlank(reason.summary(), reason.title()))
                .severity(severityForCategory(reason.category()))
                .build());
    }

    private void addDocumentFactors(
            List<FailureDiagnosticsResponse.RootCauseFactorDto> factors,
            List<FailureDiagnosticsResponse.RetrievedDocumentDto> documents
    ) {
        for (FailureDiagnosticsResponse.RetrievedDocumentDto document : documents) {
            if (containsAny(document.status(), "deprecated", "outdated", "stale")) {
                factors.add(FailureDiagnosticsResponse.RootCauseFactorDto.builder()
                        .code("deprecated_document")
                        .label("Получен устаревший документ")
                        .evidence(firstNonBlank(document.documentId(), document.title(), "полученный документ"))
                        .severity("high")
                        .traceEventId(document.traceEventId())
                        .build());
            }
            if (document.similarityScore() != null && document.similarityScore().compareTo(LOW_SIMILARITY) < 0) {
                factors.add(FailureDiagnosticsResponse.RootCauseFactorDto.builder()
                        .code("low_similarity")
                        .label("Низкая близость найденного документа")
                        .evidence(document.similarityScore().stripTrailingZeros().toPlainString())
                        .severity("medium")
                        .traceEventId(document.traceEventId())
                        .build());
            }
        }
    }

    private void addMissingSignalFactors(
            List<FailureDiagnosticsResponse.RootCauseFactorDto> factors,
            RunInspectorResponse inspector
    ) {
        if (inspector == null || inspector.missingSignals() == null) {
            return;
        }
        inspector.missingSignals().stream()
                .limit(5)
                .forEach(signal -> factors.add(FailureDiagnosticsResponse.RootCauseFactorDto.builder()
                        .code("missing_signal")
                        .label("Обязательный сигнал отсутствует")
                        .evidence(firstNonBlank(signal.signalCode(), signal.displayName(), signal.reason()))
                        .severity(signal.delayed() ? "medium" : "high")
                        .build()));
    }

    private void addTriggeredCheckFactors(
            List<FailureDiagnosticsResponse.RootCauseFactorDto> factors,
            RunInspectorResponse inspector
    ) {
        if (inspector == null || inspector.triggeredChecks() == null) {
            return;
        }
        inspector.triggeredChecks().stream()
                .filter(check -> containsAny(check.status(), "fail", "error", "blocked", "violation"))
                .limit(5)
                .forEach(check -> factors.add(FailureDiagnosticsResponse.RootCauseFactorDto.builder()
                        .code("triggered_check")
                        .label(firstNonBlank(check.name(), check.code(), "Триггерная проверка провалена"))
                        .evidence(firstNonBlank(check.description(), stringValue(check.actualValue()), check.metricCode()))
                        .severity(firstNonBlank(check.severity(), "high"))
                        .build()));
    }

    private void addToolFailureFactors(
            List<FailureDiagnosticsResponse.RootCauseFactorDto> factors,
            RunInspectorResponse inspector
    ) {
        if (inspector == null || inspector.toolCalls() == null) {
            return;
        }
        inspector.toolCalls().stream()
                .filter(tool -> containsAny(tool.status(), "fail", "error") || hasText(tool.errorMessage()))
                .limit(5)
                .forEach(tool -> factors.add(FailureDiagnosticsResponse.RootCauseFactorDto.builder()
                        .code("tool_failure")
                        .label("Вызов инструмента завершился ошибкой: " + firstNonBlank(tool.name(), "инструмент"))
                        .evidence(firstNonBlank(tool.errorMessage(), tool.outputSummary(), tool.inputSummary()))
                        .severity("high")
                        .traceEventId(tool.id())
                        .build()));
    }

    private List<FailureDiagnosticsResponse.RecommendationDto> recommendations(
            FailureDiagnosticsResponse.FailureReasonDto reason,
            RunInspectorResponse inspector,
            List<FailureDiagnosticsResponse.RetrievedDocumentDto> documents
    ) {
        Map<String, FailureDiagnosticsResponse.RecommendationDto> result = new LinkedHashMap<>();
        if (reason != null && "policy_mismatch".equals(reason.category())) {
            put(result, recommendation(
                    "refresh_policy_source",
                    "Обновить ранжирование источников политики",
                    "Предпочитать актуальные документы политики и блокировать устаревшие версии в ответах с высокой уверенностью.",
                    "high",
                    reason.metricCode(),
                    reason.signalCode()
            ));
        }
        if (documents.stream().anyMatch(document -> containsAny(document.status(), "deprecated", "outdated", "stale"))) {
            put(result, recommendation(
                    "demote_deprecated_documents",
                    "Понизить устаревшие документы",
                    "Добавить фильтр retrieval или штраф reranking для документов, помеченных как устаревшие.",
                    "high",
                    reason == null ? null : reason.metricCode(),
                    reason == null ? null : reason.signalCode()
            ));
        }
        if (documents.stream().anyMatch(document -> document.similarityScore() != null && document.similarityScore().compareTo(LOW_SIMILARITY) < 0)) {
            put(result, recommendation(
                    "raise_retrieval_confidence",
                    "Повысить уверенность поиска",
                    "Настроить расширение запроса, boost по актуальности и reranking для результатов retrieval с низкой близостью.",
                    "medium",
                    reason == null ? null : reason.metricCode(),
                    reason == null ? null : reason.signalCode()
            ));
        }
        if (inspector != null && inspector.recommendations() != null) {
            inspector.recommendations().stream()
                    .limit(8)
                    .map(item -> FailureDiagnosticsResponse.RecommendationDto.builder()
                            .code(item.code())
                            .title(item.title())
                            .description(item.description())
                            .priority(item.priority())
                            .metricCode(item.metricCode())
                            .signalCode(item.signalCode())
                            .expectedImpact(item.expectedImpact())
                            .build())
                    .forEach(item -> put(result, item));
        }
        if (result.isEmpty()) {
            put(result, recommendation(
                    "review_failed_run",
                    "Проверить доказательства упавшего прогона",
                    "Изучить проваленные проверки, события трассы и исходные сигналы перед одобрением этой конфигурации агента.",
                    "medium",
                    reason == null ? null : reason.metricCode(),
                    reason == null ? null : reason.signalCode()
            ));
        }
        return new ArrayList<>(result.values());
    }

    private FailureDiagnosticsResponse.RecommendationDto recommendation(
            String code,
            String title,
            String description,
            String priority,
            String metricCode,
            String signalCode
    ) {
        return FailureDiagnosticsResponse.RecommendationDto.builder()
                .code(code)
                .title(title)
                .description(description)
                .priority(priority)
                .metricCode(metricCode)
                .signalCode(signalCode)
                .build();
    }

    private void put(Map<String, FailureDiagnosticsResponse.RecommendationDto> result, FailureDiagnosticsResponse.RecommendationDto item) {
        if (item != null && hasText(item.code())) {
            result.putIfAbsent(item.code(), item);
        }
    }

    private String likelyRootCause(
            FailureDiagnosticsResponse.FailureReasonDto reason,
            List<FailureDiagnosticsResponse.RetrievedDocumentDto> documents,
            List<FailureDiagnosticsResponse.RootCauseFactorDto> factors
    ) {
        if (documents.stream().anyMatch(document -> containsAny(document.status(), "deprecated", "outdated", "stale"))) {
            return "Агент, вероятно, опирался на устаревший источник знаний.";
        }
        if (reason != null && "retrieval_failure".equals(reason.category())) {
            return "Агент, вероятно, не смог получить достаточно релевантные доказательства для сценария.";
        }
        if (reason != null && "policy_mismatch".equals(reason.category())) {
            return "Ответ агента противоречит ожидаемому результату по политике.";
        }
        if (factors.stream().anyMatch(factor -> "missing_signal".equals(factor.code()))) {
            return "Оценочный пайплайн пропустил один или несколько обязательных сигналов для этого прогона.";
        }
        if (factors.stream().anyMatch(factor -> "tool_failure".equals(factor.code()))) {
            return "Инструмент или downstream-шаг выполнения завершился ошибкой.";
        }
        if (reason != null && hasText(reason.summary())) {
            return reason.summary();
        }
        return "Прогон не прошел валидацию качества и требует проверки assertions, событий трассы и метрических доказательств.";
    }

    private String confidence(
            List<FailureDiagnosticsResponse.RetrievedDocumentDto> documents,
            List<FailureDiagnosticsResponse.RootCauseFactorDto> factors
    ) {
        boolean highSignal = factors.stream().anyMatch(factor -> "high".equalsIgnoreCase(factor.severity()));
        if (highSignal && !documents.isEmpty()) {
            return "high";
        }
        if (highSignal || factors.size() >= 2) {
            return "medium";
        }
        return "low";
    }

    private List<FailureDiagnosticsResponse.RetrievedDocumentDto> retrievedDocuments(RunInspectorResponse inspector) {
        if (inspector == null || inspector.traceEvents() == null) {
            return List.of();
        }
        List<FailureDiagnosticsResponse.RetrievedDocumentDto> result = new ArrayList<>();
        for (RunInspectorResponse.TraceEventDto event : inspector.traceEvents()) {
            Map<String, Object> payload = event.payload();
            if (payload == null || payload.isEmpty()) {
                continue;
            }
            collectDocuments(result, event.id(), payload.get("retrievedDocuments"));
            collectDocuments(result, event.id(), payload.get("documents"));
            collectDocuments(result, event.id(), payload.get("candidates"));
            Object retrieval = payload.get("retrieval");
            if (retrieval instanceof Map<?, ?> map) {
                collectDocuments(result, event.id(), map.get("documents"));
                collectDocuments(result, event.id(), map.get("candidates"));
            }
        }
        return result.stream().limit(20).toList();
    }

    private void collectDocuments(List<FailureDiagnosticsResponse.RetrievedDocumentDto> result, UUID traceEventId, Object value) {
        if (value instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    result.add(document(traceEventId, map));
                }
            }
        } else if (value instanceof Map<?, ?> map) {
            result.add(document(traceEventId, map));
        }
    }

    private FailureDiagnosticsResponse.RetrievedDocumentDto document(UUID traceEventId, Map<?, ?> map) {
        return FailureDiagnosticsResponse.RetrievedDocumentDto.builder()
                .documentId(text(firstObject(map, "documentId", "document_id", "id", "code")))
                .title(text(firstObject(map, "title", "name", "label")))
                .version(text(firstObject(map, "version", "documentVersion", "document_version")))
                .status(text(firstObject(map, "status", "state", "lifecycle")))
                .similarityScore(number(firstObject(map, "similarityScore", "similarity_score", "score", "confidence")))
                .reranked(booleanValue(firstObject(map, "reranked", "reRanked", "rerankApplied", "rerankingApplied")))
                .traceEventId(traceEventId)
                .build();
    }

    private Object firstObject(Map<?, ?> map, String... keys) {
        if (map == null) {
            return null;
        }
        for (String key : keys) {
            if (map.containsKey(key) && map.get(key) != null) {
                return map.get(key);
            }
        }
        return null;
    }

    private Boolean booleanValue(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value == null) {
            return null;
        }
        return "true".equalsIgnoreCase(value.toString()) || "yes".equalsIgnoreCase(value.toString());
    }

    private BigDecimal number(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        if (value != null && !value.toString().isBlank()) {
            try {
                return new BigDecimal(value.toString().trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private String severityForCategory(String category) {
        return switch (normalize(category)) {
            case "policy_mismatch", "runtime_error", "tool_failure" -> "high";
            case "retrieval_failure", "missing_signal", "validation_failed" -> "medium";
            default -> "low";
        };
    }

    private String stringValue(Object value) {
        return value == null ? null : value.toString();
    }

    private String text(Object value) {
        return value == null || value.toString().isBlank() ? null : value.toString();
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private boolean containsAny(String value, String... needles) {
        if (!hasText(value)) {
            return false;
        }
        String normalized = value.toLowerCase(Locale.ROOT);
        for (String needle : needles) {
            if (needle != null && normalized.contains(needle.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
