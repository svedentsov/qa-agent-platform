package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityDecisionGuard.DecisionRequest;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityDecisionGuard.DecisionRejectedException;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityDecisionPort.BaselineHead;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityDecisionPort.DecideCommand;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityDecisionPort.DecisionCommitted;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityDecisionPort.GoldenCommand;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.DecisionSubtype;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.HumanVerdict;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.Recommendation;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvaluatorVersionRef;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_POLICY_MANAGE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATOR_APPROVE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATOR_APPROVE_OVERRIDE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.NOT_FOUND;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.PRECONDITION_FAILED;

@Service
public final class PushEvaluatorQualityDecisionService {

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushEvaluatorQualityDecisionPort decisions;
    private final PushEvaluatorQualityComparisonPort comparisons;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final PushEvaluatorQualityDecisionGuard guard;
    private final Clock clock;

    @Autowired
    public PushEvaluatorQualityDecisionService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushEvaluatorQualityDecisionPort decisions,
        PushEvaluatorQualityComparisonPort comparisons,
        com.fasterxml.jackson.databind.ObjectMapper mapper
    ) {
        this(projects, permissions, decisions, comparisons, mapper,
            Clock.systemUTC());
    }

    PushEvaluatorQualityDecisionService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushEvaluatorQualityDecisionPort decisions,
        PushEvaluatorQualityComparisonPort comparisons,
        com.fasterxml.jackson.databind.ObjectMapper mapper,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.decisions = Objects.requireNonNull(decisions, "decisions");
        this.comparisons = Objects.requireNonNull(comparisons, "comparisons");
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
        this.guard = new PushEvaluatorQualityDecisionGuard();
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<DecisionCommitted> decide(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId,
        HumanVerdict verdict,
        String rationale,
        boolean override,
        String recommendationSnapshot,
        String bodyContentHash,
        String ifMatch,
        String idempotencyKey,
        UUID correlationId
    ) {
        String evaluator = evaluator(evaluatorCode);
        if (verdict == null || verdict == HumanVerdict.PENDING) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "FINAL_HUMAN_VERDICT_REQUIRED"
            ));
        }
        String expectedHash = etag(ifMatch);
        if (!expectedHash.equals(bodyContentHash)) {
            return Mono.error(new PushQualityFailure(
                PRECONDITION_FAILED, "DECISION_BODY_AND_IF_MATCH_DIFFER"
            ));
        }
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_EVALUATOR_APPROVE)
                .thenReturn(identity))
            .flatMap(identity -> Mono.zip(
                decisions.context(projectId, evaluator, comparisonId)
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        NOT_FOUND, "EVALUATOR_QUALITY_COMPARISON_NOT_FOUND"
                    ))),
                permissions.can(PUSH_QUALITY_EVALUATOR_APPROVE_OVERRIDE)
            ).flatMap(parts -> {
                var context = parts.getT1();
                if (!context.recommendation().name().equals(recommendationSnapshot)) {
                    return Mono.error(new PushQualityFailure(
                        PRECONDITION_FAILED,
                        "RECOMMENDATION_SNAPSHOT_STALE"
                    ));
                }
                DecisionSubtype subtype = subtype(
                    context.type(), verdict, override
                );
                Recommendation recommendation = new Recommendation(
                    context.recommendation(), context.policyVersionId(),
                    context.recommendationReasons() == null
                        ? List.of()
                        : java.util.stream.StreamSupport.stream(
                            context.recommendationReasons().spliterator(), false
                        ).map(node -> node.asText()).toList(),
                    List.of(), List.of(), 0, context.contentHash()
                );
                try {
                    guard.validate(new DecisionRequest(
                        context.status(), context.type(), recommendation,
                        verdict, subtype, rationale, actor(identity),
                        context.candidate().authorId(),
                        context.evidenceParticipants(), parts.getT2(),
                        expectedHash, context.baselineHeadRevisionAtCreation(),
                        context.currentBaselineHeadRevision()
                    ));
                } catch (DecisionRejectedException rejected) {
                    return Mono.error(new PushQualityFailure(
                        PRECONDITION_FAILED, rejected.code(), rejected
                    ));
                }
                String actor = actor(identity);
                String requestHash = canonicalizer.sha256(Map.of(
                    "command", "EVALUATOR_QUALITY_DECISION",
                    "comparisonId", comparisonId,
                    "verdict", verdict,
                    "subtype", subtype,
                    "rationale", rationale == null ? "" : rationale.trim(),
                    "recommendation", context.recommendation(),
                    "contentHash", expectedHash,
                    "baselineHeadRevision", context.currentBaselineHeadRevision()
                ));
                return decisions.decide(new DecideCommand(
                        UUID.randomUUID(), context, verdict, subtype,
                        normalizeRationale(rationale), actor,
                        keyHash(idempotencyKey), requestHash,
                        correlationId == null ? UUID.randomUUID() : correlationId,
                        Instant.now(clock)
                    ))
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        CONFLICT,
                        "DECISION_CONFLICT_OR_IDEMPOTENCY_MISMATCH"
                    )));
            }));
    }

    public Mono<BaselineHead> golden(
        UUID projectId,
        String evaluatorCode,
        UUID versionId,
        boolean pin,
        long expectedHeadRevision,
        String rationale,
        String idempotencyKey,
        UUID correlationId
    ) {
        String evaluator = evaluator(evaluatorCode);
        if (expectedHeadRevision < 0 || pin && versionId == null) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_BASELINE_SELECTOR_INVALID"
            ));
        }
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(
                    PUSH_QUALITY_EVALUATION_POLICY_MANAGE
                ).thenReturn(identity))
            .flatMap(identity -> (pin
                ? comparisons.findVersion(evaluator, versionId)
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        NOT_FOUND, "GOLDEN_EVALUATOR_VERSION_NOT_FOUND"
                    )))
                    .map(Optional::of)
                : Mono.just(Optional.<EvaluatorVersionRef>empty()))
                .flatMap(selected -> {
                    var version = selected.orElse(null);
                    String actor = actor(identity);
                    String requestHash = canonicalizer.sha256(Map.of(
                        "command", pin ? "GOLDEN_PIN" : "GOLDEN_UNPIN",
                        "projectId", projectId,
                        "evaluatorCode", evaluator,
                        "versionId", version == null
                            ? "NONE" : version.versionId(),
                        "expectedHeadRevision", expectedHeadRevision,
                        "rationale", rationale == null ? "" : rationale.trim()
                    ));
                    return decisions.golden(new GoldenCommand(
                        UUID.randomUUID(), projectId, evaluator,
                            version, pin, expectedHeadRevision,
                            actor, normalizeRationale(rationale),
                            keyHash(idempotencyKey), requestHash,
                            correlationId == null ? UUID.randomUUID() : correlationId,
                            Instant.now(clock)
                        ))
                        .switchIfEmpty(Mono.error(new PushQualityFailure(
                            CONFLICT,
                            "GOLDEN_BASELINE_CONFLICT_OR_IDEMPOTENCY_MISMATCH"
                        )));
                }));
    }

    public Mono<BaselineHead> head(UUID projectId, String evaluatorCode) {
        String evaluator = evaluator(evaluatorCode);
        return projects.requireProjectAccess(projectId)
            .then(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .then(decisions.head(projectId, evaluator));
    }

    private static DecisionSubtype subtype(
        ComparisonType type,
        HumanVerdict verdict,
        boolean override
    ) {
        if (verdict == HumanVerdict.REVOKED) return DecisionSubtype.REVOKE;
        if (verdict == HumanVerdict.APPROVED
            && type == ComparisonType.INITIAL_BASELINE) {
            return DecisionSubtype.INITIAL_BASELINE;
        }
        return override ? DecisionSubtype.OVERRIDE : DecisionSubtype.STANDARD;
    }

    private static String normalizeRationale(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String keyHash(String value) {
        if (value == null || value.isBlank() || value.length() < 16
            || value.length() > 128) {
            throw new PushQualityFailure(
                BAD_REQUEST, "IDEMPOTENCY_KEY_MUST_HAVE_16_TO_128_CHARACTERS"
            );
        }
        return PushEvaluatorQualityPolicyService.sha256Text(value.trim());
    }

    private static String etag(String value) {
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.PRECONDITION_REQUIRED,
                "IF_MATCH_REQUIRED"
            );
        }
        String result = value.trim();
        if (result.startsWith("W/")) result = result.substring(2).trim();
        if (result.startsWith("\"") && result.endsWith("\"")
            && result.length() > 1) {
            result = result.substring(1, result.length() - 1);
        }
        return result;
    }

    private static String evaluator(String value) {
        String code = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!code.matches("[A-Z][A-Z0-9_]{1,119}")) {
            throw new PushQualityFailure(BAD_REQUEST, "INVALID_EVALUATOR_CODE");
        }
        return code;
    }

    private static String actor(RequestIdentity identity) {
        if (identity == null || !identity.trustedForWorkflow()) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.UNAUTHORIZED,
                "TRUSTED_DECISION_ACTOR_REQUIRED"
            );
        }
        String value = identity.userId() == null
            ? identity.username() : identity.userId();
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.UNAUTHORIZED,
                "TRUSTED_DECISION_ACTOR_REQUIRED"
            );
        }
        return value.trim();
    }
}
