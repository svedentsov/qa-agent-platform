package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityLifecyclePort.CommandType;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityLifecyclePort.LifecycleCommand;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityLifecyclePort.LifecycleResult;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATOR_APPROVE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.NOT_FOUND;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.UNAUTHORIZED;

@Service
public final class PushEvaluatorQualityLifecycleService {

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushEvaluatorQualityLifecyclePort lifecycle;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final Clock clock;

    @Autowired
    public PushEvaluatorQualityLifecycleService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushEvaluatorQualityLifecyclePort lifecycle,
        com.fasterxml.jackson.databind.ObjectMapper mapper
    ) {
        this(projects, permissions, lifecycle, mapper, Clock.systemUTC());
    }

    PushEvaluatorQualityLifecycleService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushEvaluatorQualityLifecyclePort lifecycle,
        com.fasterxml.jackson.databind.ObjectMapper mapper,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle");
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<LifecycleResult> cancel(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId,
        String idempotencyKey,
        UUID correlationId
    ) {
        return execute(
            projectId, evaluatorCode, comparisonId, idempotencyKey,
            correlationId, CommandType.COMPARISON_CANCEL
        );
    }

    public Mono<LifecycleResult> retry(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId,
        String idempotencyKey,
        UUID correlationId
    ) {
        return execute(
            projectId, evaluatorCode, comparisonId, idempotencyKey,
            correlationId, CommandType.COMPARISON_RETRY
        );
    }

    private Mono<LifecycleResult> execute(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId,
        String idempotencyKey,
        UUID correlationId,
        CommandType type
    ) {
        String evaluator = evaluator(evaluatorCode);
        if (comparisonId == null) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "COMPARISON_ID_REQUIRED"
            ));
        }
        String key = idempotencyKey(idempotencyKey);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(
                    PUSH_QUALITY_EVALUATOR_APPROVE
                )
                .thenReturn(identity))
            .flatMap(identity -> lifecycle.exists(
                    projectId, evaluator, comparisonId
                )
                .filter(Boolean::booleanValue)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    NOT_FOUND, "EVALUATOR_QUALITY_COMPARISON_NOT_FOUND"
                )))
                .then(Mono.defer(() -> {
                    Instant now = clock.instant();
                    String actor = actor(identity);
                    String requestHash = canonicalizer.sha256(java.util.Map.of(
                        "command", type.name(),
                        "projectId", projectId,
                        "evaluatorCode", evaluator,
                        "comparisonId", comparisonId
                    ));
                    return lifecycle.execute(new LifecycleCommand(
                        projectId, evaluator, comparisonId, actor, type,
                        PushEvaluatorQualityPolicyService.sha256Text(key),
                        requestHash,
                        correlationId == null ? UUID.randomUUID() : correlationId,
                        now
                    ));
                })))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT,
                type == CommandType.COMPARISON_CANCEL
                    ? "COMPARISON_CANCEL_CONFLICT_OR_IDEMPOTENCY_MISMATCH"
                    : "COMPARISON_RETRY_CONFLICT_OR_IDEMPOTENCY_MISMATCH"
            )));
    }

    private static String evaluator(String value) {
        String result = value == null ? ""
            : value.trim().toUpperCase(Locale.ROOT);
        if (!result.matches("[A-Z][A-Z0-9_]{1,119}")) {
            throw new PushQualityFailure(BAD_REQUEST, "INVALID_EVALUATOR_CODE");
        }
        return result;
    }

    private static String idempotencyKey(String value) {
        if (value == null || value.isBlank() || value.length() < 16
            || value.length() > 128) {
            throw new PushQualityFailure(
                BAD_REQUEST, "IDEMPOTENCY_KEY_MUST_HAVE_16_TO_128_CHARACTERS"
            );
        }
        return value.trim();
    }

    private static String actor(RequestIdentity identity) {
        if (identity == null || !identity.trustedForWorkflow()) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "TRUSTED_COMPARISON_ACTOR_REQUIRED"
            );
        }
        String value = identity.userId() == null
            ? identity.username() : identity.userId();
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "TRUSTED_COMPARISON_ACTOR_REQUIRED"
            );
        }
        return value.trim();
    }
}
