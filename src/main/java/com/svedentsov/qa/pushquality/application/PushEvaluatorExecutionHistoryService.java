package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application
        .PushEvaluatorExecutionHistoryPort.ExecutionQuery;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts
        .ExecutionDetail;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts
        .ExecutionPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts
        .ExecutionSummary;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROMPT_EDIT;
import static com.svedentsov.qa.pushquality.domain
        .PushEvaluatorDefinitionContracts.evaluatorCode;
import static com.svedentsov.qa.pushquality.domain
        .PushEvaluatorExecutionContracts.CONTRACT_VERSION;

/** Authorized cursor pagination for safe per-evaluator run history. */
@Service
public final class PushEvaluatorExecutionHistoryService {

    private static final Set<String> STATUSES = Set.of(
            "VALIDATING", "EVALUATING", "AGGREGATING", "COMPLETED",
            "FAILED", "CANCELLED"
    );

    private final PushProjectScopeAuthorizer projectAuthorizer;
    private final PermissionDecisionService permissions;
    private final PushEvaluatorExecutionHistoryPort history;

    public PushEvaluatorExecutionHistoryService(
            PushProjectScopeAuthorizer projectAuthorizer,
            PermissionDecisionService permissions,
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
                .then(permissions.require(PUSH_QUALITY_PROMPT_EDIT))
                .then(history.find(projectId, code, runId))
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

    private Mono<Void> authorize(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return projectAuthorizer.requireProjectAccess(projectId)
                .then(permissions.require(PUSH_QUALITY_PROFILE_READ));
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
