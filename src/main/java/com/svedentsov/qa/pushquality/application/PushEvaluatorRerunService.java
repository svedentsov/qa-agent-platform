package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.Operation;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.Target;
import com.svedentsov.qa.pushquality.domain.PushOperationContracts.EvaluatorRerunScope;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;
import static com.svedentsov.qa.pushquality.domain.PushOperationContracts.OperationKind.EVALUATOR_RERUN_CREATE;
import static com.svedentsov.qa.pushquality.domain.PushOperationContracts.identity;

/** Authorized command boundary for an immutable audit's selected evaluator. */
@Service
public final class PushEvaluatorRerunService {

    private static final int MAX_IDEMPOTENCY_KEY_CHARS = 200;
    private static final Duration APPROVAL_LIFETIME = Duration.ofDays(30);
    private final PushProjectScopeAuthorizer authorizer;
    private final PushRunRepositoryPort runs;
    private final PushEvaluatorRerunPort reruns;
    private final PushEvaluatorRerunExecutionContextReader executionContext;
    private final Clock clock;

    @Autowired
    public PushEvaluatorRerunService(
        PushProjectScopeAuthorizer authorizer,
        PushRunRepositoryPort runs,
        PushEvaluatorRerunPort reruns,
        PushEvaluatorRerunExecutionContextReader executionContext
    ) {
        this(authorizer, runs, reruns, executionContext, Clock.systemUTC());
    }

    PushEvaluatorRerunService(
        PushProjectScopeAuthorizer authorizer,
        PushRunRepositoryPort runs,
        PushEvaluatorRerunPort reruns,
        PushEvaluatorRerunExecutionContextReader executionContext,
        Clock clock
    ) {
        this.authorizer = Objects.requireNonNull(authorizer, "authorizer");
        this.runs = Objects.requireNonNull(runs, "runs");
        this.reruns = Objects.requireNonNull(reruns, "reruns");
        this.executionContext = Objects.requireNonNull(
            executionContext,
            "executionContext"
        );
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<Operation> create(
        UUID sourceRunId,
        String idempotencyKey,
        String requestedEvaluatorCode,
        Target target
    ) {
        if (sourceRunId == null) {
            return Mono.error(notFound());
        }
        String keyHash = idempotencyHash(idempotencyKey);
        String evaluatorCode = normalizeEvaluatorCode(requestedEvaluatorCode);
        Target selectedTarget = Objects.requireNonNull(target, "target");
        return authorizedRun(sourceRunId)
            .flatMap(scope -> {
                Instant now = clock.instant();
                String fingerprint = PushOperationContractsFingerprint.create(
                    scope.run().projectId(), sourceRunId, evaluatorCode,
                    selectedTarget
                );
                var operation = identity(
                    EVALUATOR_RERUN_CREATE,
                    new EvaluatorRerunScope(
                        scope.run().projectId(), sourceRunId,
                        evaluatorCode
                    ),
                    idempotencyKey,
                    keyHash,
                    fingerprint
                );
                return reruns.findReplay(
                        scope.run().projectId(),
                        sourceRunId,
                        operation.idempotencyKeyHash(),
                        operation.requestFingerprint(),
                        operation.generation()
                    )
                    .switchIfEmpty(Mono.defer(() -> executionContext.freeze(
                            scope.run().projectId(),
                            sourceRunId,
                            evaluatorCode
                        )
                        .flatMap(frozen -> {
                            Instant approvalExpiry = now
                                .plus(APPROVAL_LIFETIME);
                            if (frozen.sourceRetentionDeadline()
                                .isBefore(approvalExpiry)) {
                                approvalExpiry = frozen.sourceRetentionDeadline();
                            }
                            if (!approvalExpiry.isAfter(now)) {
                                return Mono.error(new PushQualityFailure(
                                    CONFLICT,
                                    "EVALUATOR_RERUN_SOURCE_CONTENT_EXPIRED"
                                ));
                            }
                            return reruns.create(new PushEvaluatorRerunPort.Create(
                                UUID.randomUUID(),
                                UUID.randomUUID(),
                                scope.run().projectId(),
                                sourceRunId,
                                evaluatorCode,
                                operation.idempotencyKeyHash(),
                                operation.requestFingerprint(),
                                operation.generation(),
                                scope.actorId(),
                                now,
                                approvalExpiry,
                                frozen.pinned()
                            ));
                        })));
            });
    }

    public Mono<Operation> find(UUID sourceRunId, UUID operationId) {
        if (sourceRunId == null || operationId == null) {
            return Mono.error(notFound());
        }
        return authorizedRun(sourceRunId)
            .flatMap(scope -> reruns.find(
                scope.run().projectId(), sourceRunId, operationId
            ))
            .switchIfEmpty(Mono.error(notFound()));
    }

    private Mono<AuthorizedRun> authorizedRun(UUID sourceRunId) {
        return runs.findById(sourceRunId)
            .switchIfEmpty(Mono.error(notFound()))
            .flatMap(run -> authorizer.requireProjectAccess(run.projectId())
                .flatMap(actor -> run.status() == RunStatus.COMPLETED
                    ? Mono.just(new AuthorizedRun(run, actor(actor)))
                    : Mono.error(new PushQualityFailure(
                        CONFLICT,
                        "EVALUATOR_RERUN_SOURCE_AUDIT_NOT_COMPLETED"
                    ))));
    }

    private static String normalizeEvaluatorCode(String code) {
        if (code == null || code.isBlank() || code.length() > 120) {
            throw new PushQualityFailure(BAD_REQUEST,
                "EVALUATOR_RERUN_EVALUATOR_CODE_INVALID");
        }
        try {
            return com.svedentsov.qa.pushquality.domain
                .PushEvaluatorRerunContracts.evaluatorCode(
                    code.trim().toUpperCase(Locale.ROOT)
                );
        } catch (IllegalArgumentException invalid) {
            throw new PushQualityFailure(BAD_REQUEST,
                "EVALUATOR_RERUN_EVALUATOR_CODE_INVALID", invalid);
        }
    }

    private static String idempotencyHash(String rawKey) {
        if (rawKey == null || rawKey.isBlank()
            || rawKey.length() > MAX_IDEMPOTENCY_KEY_CHARS
            || rawKey.codePoints().anyMatch(Character::isISOControl)) {
            throw new PushQualityFailure(PRECONDITION_REQUIRED,
                "Idempotency-Key must contain 1..200 safe characters");
        }
        return sha256(rawKey.trim());
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }

    private static String actor(PushActor identity) {
        String value = identity.userId();
        if (value == null || value.isBlank()) {
            value = identity.username().orElse(null);
        }
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(UNAUTHORIZED,
                "Trusted actor identity is required");
        }
        return value.trim();
    }

    private static PushQualityFailure notFound() {
        return new PushQualityFailure(
            NOT_FOUND,
            "EVALUATOR_RERUN_OPERATION_NOT_FOUND"
        );
    }

    private record AuthorizedRun(Run run, String actorId) { }

    private static final class PushOperationContractsFingerprint {
        private static String create(
            UUID projectId,
            UUID runId,
            String evaluatorCode,
            Target target
        ) {
            return com.svedentsov.qa.pushquality.domain.PushOperationContracts
                .framedFingerprint(
                    "evaluator-rerun-request-v1",
                    projectId.toString(), runId.toString(), evaluatorCode,
                    target.kind().name()
                );
        }
    }
}
