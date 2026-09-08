package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionHistoryPort.ExecutionQuery;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorAttemptResultContracts.ExecutionAttemptResult;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.*;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.LLM_TRACE_READ;
import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.PROFILE_READ;
import static com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.evaluatorCode;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.CONTRACT_VERSION;

/**
 * Authorized cursor pagination for safe per-evaluator run history.
 */
@Service
public final class PushEvaluatorExecutionHistoryService {

    private static final Set<String> STATUSES = Set.of(
        "VALIDATING", "EVALUATING", "AGGREGATING", "COMPLETED",
        "FAILED", "CANCELLED"
    );

    private final PushProjectScopeAuthorizer projectAuthorizer;
    private final PushPermissionPort permissions;
    private final PushEvaluatorExecutionHistoryPort history;

    public PushEvaluatorExecutionHistoryService(
        PushProjectScopeAuthorizer projectAuthorizer,
        PushPermissionPort permissions,
        PushEvaluatorExecutionHistoryPort history
    ) {
        this.projectAuthorizer = Objects.requireNonNull(
            projectAuthorizer,
            "projectAuthorizer"
        );
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.history = Objects.requireNonNull(history, "history");
    }

    public Mono<ExecutionPage> list(
        UUID projectId,
        String evaluatorCode,
        Integer evaluatorVersion,
        String status,
        UUID profileId,
        UUID runId,
        Instant from,
        Instant to,
        String cursor,
        int limit
    ) {
        String code = code(evaluatorCode);
        Integer normalizedVersion = version(evaluatorVersion);
        int boundedLimit = Math.min(100, Math.max(1, limit));
        String normalizedStatus = status(status);
        if (from != null && to != null && !from.isBefore(to)) {
            return badRequest("PUSH_EVALUATOR_EXECUTION_TIME_RANGE_INVALID");
        }
        CursorCoordinate coordinate = cursor(cursor);
        ExecutionQuery query = new ExecutionQuery(
            projectId,
            code,
            normalizedVersion,
            normalizedStatus,
            null,
            profileId,
            runId,
            from,
            to,
            coordinate == null ? null : coordinate.startedAt(),
            coordinate == null ? null : coordinate.runId(),
            boundedLimit + 1
        );
        return authorize(projectId)
            .then(history.list(query).collectList())
            .map(rows -> page(projectId, code, boundedLimit, rows));
    }

    public Mono<ExecutionDetail> detail(
        UUID projectId,
        String evaluatorCode,
        UUID runId
    ) {
        String code = code(evaluatorCode);
        Objects.requireNonNull(runId, "runId");
        return authorize(projectId)
            .then(permissions.require(LLM_TRACE_READ))
            .then(Mono.defer(() -> history.find(projectId, code, runId)))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.NOT_FOUND,
                "PUSH_EVALUATOR_EXECUTION_NOT_FOUND"
            )))
            .flatMap(execution -> history.findRows(
                    projectId,
                    code,
                    runId
                )
                .collectList()
                .zipWith(history.findLlmExchanges(
                    projectId,
                    code,
                    runId
                ).collectList())
                .map(content -> new ExecutionDetail(
                    CONTRACT_VERSION,
                    execution,
                    content.getT1(),
                    content.getT2(),
                    true,
                    false,
                    false,
                    false
                )));
    }

    public Mono<ExecutionResults> results(
        UUID projectId,
        String evaluatorCode,
        UUID runId
    ) {
        String code = code(evaluatorCode);
        Objects.requireNonNull(runId, "runId");
        return authorize(projectId)
            .then(Mono.defer(() -> history.find(projectId, code, runId)))
            .filter(execution -> projectId.equals(execution.projectId())
                && code.equals(execution.evaluatorCode())
                && runId.equals(execution.runId()))
            .switchIfEmpty(Mono.error(executionNotFound()))
            .flatMap(execution -> history.findRows(projectId, code, runId)
                .map(row -> {
                    var result = row.result();
                    if (result.hasNonNull("evaluatorCode")
                        && !code.equals(result.path("evaluatorCode").asText())
                        || result.hasNonNull("evaluatorVersionId")
                        && !execution.evaluatorVersionId().toString().equals(
                        result.path("evaluatorVersionId").asText())) {
                        throw executionNotFound();
                    }
                    return ExecutionResultRow.from(row);
                })
                .collectList()
                .zipWith(history.findAttemptLineage(
                    projectId, runId, execution.evaluatorVersionId()
                ).map(attempt -> {
                    if (attempt.members().stream().noneMatch(member ->
                        execution.evaluatorVersionId().equals(member.evaluatorVersionId()))
                        || attempt.subjects().stream().anyMatch(subject ->
                        execution.evaluatorVersionId().equals(subject.evaluatorVersionId())
                            != code.equals(subject.evaluatorCode()))) {
                        throw executionNotFound();
                    }
                    return attempt;
                }).collectList())
                .map(content -> new ExecutionResults(
                    CONTRACT_VERSION,
                    ExecutionResultsSummary.from(execution),
                    content.getT1(),
                    content.getT2()
                )));
    }

    public Mono<ExecutionAttemptResult> attemptResult(UUID projectId, String evaluatorCode, UUID runId,
                                                      UUID attemptId, String itemRef) {
        String code = code(evaluatorCode);
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(attemptId, "attemptId");
        if (itemRef == null || !itemRef.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}")) {
            return badRequest("PUSH_EVALUATOR_ATTEMPT_MEMBER_INVALID");
        }
        return authorize(projectId).then(Mono.defer(() -> history.find(projectId, code, runId)))
            .filter(execution -> projectId.equals(execution.projectId()) && runId.equals(execution.runId())
                && code.equals(execution.evaluatorCode()))
            .switchIfEmpty(Mono.error(executionNotFound()))
            .flatMap(execution -> history.findAttemptResult(projectId, code, runId, execution.evaluatorVersionId(), attemptId, itemRef)
                .filter(result -> projectId.equals(result.projectId()) && code.equals(result.evaluatorCode())
                    && execution.evaluatorVersionId().equals(result.evaluatorVersionId()) && runId.equals(result.runId())
                    && attemptId.equals(result.attemptId()) && itemRef.equals(result.subject().itemRef()))
                .switchIfEmpty(Mono.error(executionNotFound())));
    }

    private static PushQualityFailure executionNotFound() {
        return new PushQualityFailure(
            PushQualityFailure.FailureKind.NOT_FOUND,
            "PUSH_EVALUATOR_EXECUTION_NOT_FOUND"
        );
    }

    private Mono<Void> authorize(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return projectAuthorizer.requireProjectAccess(projectId)
            .then(permissions.require(PROFILE_READ));
    }

    private static ExecutionPage page(
        UUID projectId,
        String evaluatorCode,
        int limit,
        List<ExecutionSummary> rows
    ) {
        boolean hasMore = rows.size() > limit;
        List<ExecutionSummary> items = hasMore
            ? List.copyOf(rows.subList(0, limit))
            : List.copyOf(rows);
        ExecutionSummary last = items.isEmpty()
            ? null : items.get(items.size() - 1);
        return new ExecutionPage(
            CONTRACT_VERSION,
            projectId,
            evaluatorCode,
            items,
            hasMore && last != null
                ? cursor(last.startedAt(), last.runId()) : null,
            limit
        );
    }

    private static String code(String value) {
        try {
            return evaluatorCode(value);
        } catch (IllegalArgumentException error) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.BAD_REQUEST,
                "PUSH_EVALUATOR_CODE_INVALID",
                error
            );
        }
    }

    private static String status(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toUpperCase(java.util.Locale.ROOT);
        if (!STATUSES.contains(normalized)) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.BAD_REQUEST,
                "PUSH_EVALUATOR_EXECUTION_STATUS_INVALID"
            );
        }
        return normalized;
    }

    private static Integer version(Integer value) {
        if (value == null) {
            return null;
        }
        if (value < 1) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.BAD_REQUEST,
                "PUSH_EVALUATOR_EXECUTION_VERSION_INVALID"
            );
        }
        return value;
    }

    private static String cursor(Instant startedAt, UUID runId) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(
            (startedAt + "|" + runId).getBytes(StandardCharsets.UTF_8)
        );
    }

    private static CursorCoordinate cursor(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            String decoded = new String(
                Base64.getUrlDecoder().decode(value.trim()),
                StandardCharsets.UTF_8
            );
            String[] parts = decoded.split("\\|", -1);
            if (parts.length != 2) {
                throw new IllegalArgumentException("cursor parts");
            }
            return new CursorCoordinate(
                Instant.parse(parts[0]),
                UUID.fromString(parts[1])
            );
        } catch (Exception error) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.BAD_REQUEST,
                "PUSH_EVALUATOR_EXECUTION_CURSOR_INVALID",
                error
            );
        }
    }

    private static <T> Mono<T> badRequest(String code) {
        return Mono.error(new PushQualityFailure(
            PushQualityFailure.FailureKind.BAD_REQUEST,
            code
        ));
    }

    private record CursorCoordinate(Instant startedAt, UUID runId) {
    }
}
