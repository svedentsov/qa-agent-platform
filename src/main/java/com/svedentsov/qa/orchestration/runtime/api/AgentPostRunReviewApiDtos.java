package com.svedentsov.qa.orchestration.runtime.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewAuditEvent;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewDiagnosticsSnapshot;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewRecord;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewStatus;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Post Run Review API Dtos, используемый в контуре HTTP API agent runtime.
 */
public final class AgentPostRunReviewApiDtos {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final TypeReference<List<Map<String, Object>>> CANDIDATE_REFS_TYPE = new TypeReference<>() {
    };

    private AgentPostRunReviewApiDtos() {
    }

    /**
     * Хранит компактный набор данных Review, передаваемый внутри контура HTTP API agent runtime.
     */
    public record Review(
            UUID id,
            UUID trajectoryId,
            UUID sourceTaskId,
            String tenantId,
            String projectId,
            String workspaceId,
            String sessionId,
            String runtimeModeId,
            String runtimeModeFingerprint,
            String reviewerVersion,
            String source,
            String status,
            String outcome,
            String failureType,
            String failureMessage,
            String evidenceSummary,
            UUID evidencePackageId,
            String evidencePackageHash,
            String evidenceGateVerdict,
            String evidenceGateReason,
            String evidencePolicyVersion,
            List<Map<String, Object>> candidateRefs,
            Integer retryCount,
            Instant nextRetryAt,
            Instant createdAt,
            Instant startedAt,
            Instant completedAt,
            Instant updatedAt,
            ReviewDisplay display,
            ReviewDiagnostics diagnostics,
            boolean retryable
    ) {
        static Review from(PostRunReviewRecord record) {
            return new Review(
                    record.getId(),
                    record.getTrajectoryId(),
                    record.getSourceTaskId(),
                    safe(record.getTenantId()),
                    safe(record.getProjectId()),
                    safe(record.getWorkspaceId()),
                    safe(record.getSessionId()),
                    safe(record.getRuntimeModeId()),
                    safe(record.getRuntimeModeFingerprint()),
                    safe(record.getReviewerVersion()),
                    safe(record.getSource()),
                    safe(record.getStatus()),
                    safe(record.getOutcome()),
                    safe(record.getFailureType()),
                    safe(record.getFailureMessage()),
                    safe(record.getEvidenceSummary()),
                    record.getEvidencePackageId(),
                    safe(record.getEvidencePackageHash()),
                    safe(record.getEvidenceGateVerdict()),
                    safe(record.getEvidenceGateReason()),
                    safe(record.getEvidencePolicyVersion()),
                    parseCandidateRefs(record.getCandidateRefsJson()),
                    record.getRetryCount(),
                    record.getNextRetryAt(),
                    record.getCreatedAt(),
                    record.getStartedAt(),
                    record.getCompletedAt(),
                    record.getUpdatedAt(),
                    ReviewDisplay.from(record),
                    ReviewDiagnostics.from(record),
                    PostRunReviewStatus.FAILED_RETRYABLE.name().equals(record.getStatus())
            );
        }
    }

    /**
     * Хранит компактный набор данных Review Display, передаваемый внутри контура HTTP API agent runtime.
     */
    public record ReviewDisplay(
            String statusLabel,
            String outcomeLabel,
            String failureTypeLabel,
            String sourceLabel,
            String runtimeModeLabel,
            String retryableLabel
    ) {
        static ReviewDisplay from(PostRunReviewRecord record) {
            return new ReviewDisplay(
                    AgentPostRunReviewApiDtos.statusLabel(record == null ? null : record.getStatus()),
                    AgentPostRunReviewApiDtos.outcomeLabel(record == null ? null : record.getOutcome()),
                    AgentPostRunReviewApiDtos.failureTypeLabel(record == null ? null : record.getFailureType()),
                    AgentPostRunReviewApiDtos.sourceLabel(record == null ? null : record.getSource()),
                    AgentPostRunReviewApiDtos.runtimeModeLabel(record == null ? null : record.getRuntimeModeId()),
                    PostRunReviewStatus.FAILED_RETRYABLE.name().equals(record == null ? null : record.getStatus())
                            ? "Можно повторить"
                            : "Повтор недоступен"
            );
        }
    }

    /**
     * Хранит компактный набор данных Review Diagnostics, передаваемый внутри контура HTTP API agent runtime.
     */
    public record ReviewDiagnostics(
            String state,
            String stateLabel,
            boolean terminal,
            boolean safetyBlocked,
            boolean hasCandidates,
            boolean hasRoutingFailures,
            int candidateCount,
            long durationMs,
            List<String> warnings
    ) {
        static ReviewDiagnostics from(PostRunReviewRecord record) {
            List<Map<String, Object>> refs = parseCandidateRefs(record == null ? null : record.getCandidateRefsJson());
            boolean hasFailures = refs.stream().anyMatch(ref -> "FAILED".equalsIgnoreCase(String.valueOf(ref.get("status"))));
            boolean safetyBlocked = "BLOCKED_BY_SAFETY".equals(record == null ? null : record.getOutcome());
            String status = record == null ? "" : safe(record.getStatus());
            return new ReviewDiagnostics(
                    AgentPostRunReviewApiDtos.state(record),
                    AgentPostRunReviewApiDtos.statusLabel(status),
                    isTerminal(status),
                    safetyBlocked,
                    !refs.isEmpty(),
                    hasFailures,
                    refs.size(),
                    com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewMetrics.durationMs(record),
                    AgentPostRunReviewApiDtos.warnings(record, refs, hasFailures, safetyBlocked)
            );
        }
    }

    /**
     * Хранит компактный набор данных Replay Request, передаваемый внутри контура HTTP API agent runtime.
     */
    public record ReplayRequest(
            UUID reviewId,
            boolean force,
            boolean approved,
            boolean dryRun,
            String approvalScope,
            String actor,
            String reason
    ) {
    }

    /** Cancellation accepts only a bounded reason; actor identity always comes from request context. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CancelRequest(String reason) {
    }

    /**
     * Хранит компактный набор данных Audit Event, передаваемый внутри контура HTTP API agent runtime.
     */
    public record AuditEvent(
            UUID id,
            UUID reviewId,
            String eventType,
            String eventLabel,
            String actor,
            String reason,
            Map<String, Object> details,
            Instant createdAt
    ) {
        static AuditEvent from(PostRunReviewAuditEvent event) {
            return new AuditEvent(
                    event.getId(),
                    event.getReviewId(),
                    safe(event.getEventType()),
                    auditEventLabel(event.getEventType()),
                    safe(event.getActor()),
                    safe(event.getReason()),
                    parseDetails(event.getDetailsJson()),
                    event.getCreatedAt()
            );
        }
    }

    /**
     * Хранит компактный набор данных Diagnostics, передаваемый внутри контура HTTP API agent runtime.
     */
    public record Diagnostics(
            Instant generatedAt,
            PostRunReviewDiagnosticsSnapshot.OperationalState operationalState,
            PostRunReviewDiagnosticsSnapshot.QueueStats queue,
            PostRunReviewDiagnosticsSnapshot.OutcomeStats outcomes,
            PostRunReviewDiagnosticsSnapshot.RuntimePolicy runtimePolicy,
            PostRunReviewDiagnosticsSnapshot.QualityGates qualityGates,
            List<PostRunReviewDiagnosticsSnapshot.DiagnosticItem> diagnostics,
            List<String> traceEvents,
            List<String> auditEvents,
            List<String> metricNames
    ) {
        static Diagnostics from(PostRunReviewDiagnosticsSnapshot snapshot) {
            return new Diagnostics(
                    snapshot.generatedAt(),
                    snapshot.operationalState(),
                    snapshot.queue(),
                    snapshot.outcomes(),
                    snapshot.runtimePolicy(),
                    snapshot.qualityGates(),
                    snapshot.diagnostics(),
                    snapshot.traceEvents(),
                    snapshot.auditEvents(),
                    snapshot.metricNames()
            );
        }
    }

    private static List<Map<String, Object>> parseCandidateRefs(String json) {
        if (json == null || json.isBlank() || "[]".equals(json.trim())) {
            return List.of();
        }
        try {
            return OBJECT_MAPPER.readValue(json, CANDIDATE_REFS_TYPE)
                    .stream()
                    .map(AgentRuntimeRedactor::redactMap)
                    .toList();
        } catch (JsonProcessingException ignored) {
            return List.of();
        }
    }

    private static Map<String, Object> parseDetails(String json) {
        if (json == null || json.isBlank() || "{}".equals(json.trim())) {
            return Map.of();
        }
        try {
            return AgentRuntimeRedactor.redactMap(OBJECT_MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {
            }));
        } catch (JsonProcessingException ignored) {
            return Map.of();
        }
    }

    private static String state(PostRunReviewRecord record) {
        String status = record == null ? "" : safe(record.getStatus());
        if (PostRunReviewStatus.FAILED_RETRYABLE.name().equals(status)) {
            return "retryable_failure";
        }
        if (PostRunReviewStatus.FAILED_FINAL.name().equals(status)) {
            return "final_failure";
        }
        if (PostRunReviewStatus.COMPLETED.name().equals(status) && "BLOCKED_BY_SAFETY".equals(record.getOutcome())) {
            return "safety_blocked";
        }
        return status == null || status.isBlank() ? "unknown" : status.toLowerCase(java.util.Locale.ROOT);
    }

    private static boolean isTerminal(String status) {
        return PostRunReviewStatus.COMPLETED.name().equals(status)
                || PostRunReviewStatus.SKIPPED.name().equals(status)
                || PostRunReviewStatus.FAILED_FINAL.name().equals(status);
    }

    private static List<String> warnings(
            PostRunReviewRecord record,
            List<Map<String, Object>> refs,
            boolean hasFailures,
            boolean safetyBlocked
    ) {
        if (record == null) {
            return List.of("Review не найден.");
        }
        java.util.ArrayList<String> warnings = new java.util.ArrayList<>();
        if (PostRunReviewStatus.FAILED_RETRYABLE.name().equals(record.getStatus())) {
            warnings.add("Review завершился ошибкой, но доступен повтор.");
        }
        if (PostRunReviewStatus.FAILED_FINAL.name().equals(record.getStatus())) {
            warnings.add("Review завершился финальной ошибкой, нужен ручной разбор.");
        }
        if (hasFailures) {
            warnings.add("Часть candidate refs не удалось создать или связать.");
        }
        if (safetyBlocked) {
            warnings.add("Safety gate заблокировал результат, автоматического применения нет.");
        }
        if (!refs.isEmpty() && !PostRunReviewStatus.COMPLETED.name().equals(record.getStatus())) {
            warnings.add("Есть candidate refs у незавершенного review, проверьте partial failure.");
        }
        return List.copyOf(warnings);
    }

    private static String statusLabel(String status) {
        if (status == null || status.isBlank()) {
            return "Неизвестно";
        }
        return switch (status) {
            case "QUEUED" -> "В очереди";
            case "RUNNING" -> "Выполняется";
            case "COMPLETED" -> "Завершено";
            case "SKIPPED" -> "Пропущено политикой";
            case "FAILED_RETRYABLE" -> "Ошибка, можно повторить";
            case "FAILED_FINAL" -> "Финальная ошибка";
            default -> status;
        };
    }

    private static String outcomeLabel(String outcome) {
        if (outcome == null || outcome.isBlank()) {
            return "Итог еще не определен";
        }
        return switch (outcome) {
            case "NO_OP" -> "Нечего улучшать";
            case "NOT_EVALUATED" -> "Недостаточно проверяемых доказательств";
            case "CANDIDATES_CREATED" -> "Созданы кандидаты";
            case "BLOCKED_BY_SAFETY" -> "Заблокировано safety gate";
            case "SKIPPED_BY_POLICY" -> "Пропущено политикой";
            case "FAILED" -> "Ошибка review";
            default -> outcome;
        };
    }

    private static String failureTypeLabel(String failureType) {
        if (failureType == null || failureType.isBlank()) {
            return "Ошибки нет";
        }
        return switch (failureType) {
            case "TRAJECTORY_NOT_FOUND" -> "Trajectory не найдена";
            case "EVIDENCE_ASSEMBLY_FAILED" -> "Ошибка сборки evidence";
            case "REVIEWER_TIMEOUT" -> "Reviewer превысил таймаут";
            case "REVIEWER_UNAVAILABLE" -> "Reviewer недоступен";
            case "REVIEWER_INVALID_OUTPUT" -> "Некорректный ответ reviewer";
            case "CANDIDATE_ROUTING_FAILED" -> "Ошибка маршрутизации кандидатов";
            case "RETRY_LIMIT_EXCEEDED" -> "Лимит повторов исчерпан";
            case "SKIPPED_BY_POLICY" -> "Пропущено политикой";
            default -> failureType;
        };
    }

    private static String sourceLabel(String source) {
        if (source == null || source.isBlank()) {
            return "Источник не указан";
        }
        return switch (source) {
            case "agent_runtime" -> "Agent Runtime";
            case "agent_task_board" -> "Доска задач агента";
            case "scheduled_agent" -> "Планировщик";
            case "async_delegation" -> "Асинхронная делегация";
            case "manual_replay" -> "Ручной replay";
            default -> source;
        };
    }

    private static String runtimeModeLabel(String runtimeModeId) {
        if (runtimeModeId == null || runtimeModeId.isBlank()) {
            return "Runtime mode не указан";
        }
        if ("POST_RUN_REVIEWER".equals(runtimeModeId)) {
            return "Post-run reviewer";
        }
        return runtimeModeId;
    }

    private static String auditEventLabel(String eventType) {
        if (eventType == null || eventType.isBlank()) {
            return "Событие";
        }
        return switch (eventType) {
            case "QUEUED" -> "Поставлено в очередь";
            case "RUNNING" -> "Запущено";
            case "EVIDENCE_ATTACHED" -> "Evidence прикреплен";
            case "COMPLETED" -> "Завершено";
            case "SKIPPED" -> "Пропущено";
            case "FAILED" -> "Ошибка";
            case "RETRY_QUEUED" -> "Повтор поставлен в очередь";
            case "RETRY_LIMIT_EXCEEDED" -> "Лимит повторов исчерпан";
            case "REPLAY_DRY_RUN" -> "Replay проверен без запуска";
            case "REPLAY_QUEUED" -> "Replay поставлен в очередь";
            default -> eventType;
        };
    }

    private static String safe(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }
}
