package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricCode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricThreshold;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.PolicyStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.QualityPolicyVersion;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.RiskMode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.StatisticalPolicy;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TaskType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TechnicalPolicy;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_POLICY_MANAGE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.NOT_FOUND;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.PRECONDITION_FAILED;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY;

@Service
public class PushEvaluatorQualityPolicyService {

    /**
     * Explicit bridge for numeric-only evaluators used by a binary quality
     * policy. Dataset test runs deliberately do not fabricate a categorical
     * verdict for numeric-v2 output, so the policy must own the threshold and
     * both resulting classes.
     */
    public record NumericOutcomeMapping(
        double threshold,
        String belowThreshold,
        String atOrAboveThreshold
    ) {
        public NumericOutcomeMapping {
            if (!Double.isFinite(threshold) || threshold <= 0 || threshold >= 1) {
                throw new IllegalArgumentException(
                    "numeric outcome threshold must be in (0,1)"
                );
            }
            belowThreshold = normalizeBinaryOutcome(
                belowThreshold, "belowThreshold"
            );
            atOrAboveThreshold = normalizeBinaryOutcome(
                atOrAboveThreshold, "atOrAboveThreshold"
            );
            if (belowThreshold.equals(atOrAboveThreshold)
                || !Set.of("POSITIVE", "NEGATIVE").containsAll(Set.of(
                    belowThreshold, atOrAboveThreshold
                ))) {
                throw new IllegalArgumentException(
                    "numeric outcome mapping must map opposite sides to "
                        + "POSITIVE and NEGATIVE"
                );
            }
        }

        private static String normalizeBinaryOutcome(String value, String field) {
            String normalized = value == null
                ? "" : value.trim().toUpperCase(java.util.Locale.ROOT);
            if (!Set.of("POSITIVE", "NEGATIVE").contains(normalized)) {
                throw new IllegalArgumentException(
                    field + " must be POSITIVE or NEGATIVE"
                );
            }
            return normalized;
        }
    }

    public record PolicyDraft(
        TaskType taskType,
        RiskMode riskMode,
        MetricCode primaryMetric,
        List<MetricCode> guardMetrics,
        Set<EvidenceSource> requiredSources,
        Map<String, String> outcomeMapping,
        Map<MetricCode, MetricThreshold> thresholds,
        TechnicalPolicy technicalPolicy,
        StatisticalPolicy statisticalPolicy,
        List<MandatorySliceFloor> mandatorySliceFloors,
        NumericOutcomeMapping numericOutcomeMapping
    ) {
        public PolicyDraft {
            guardMetrics = guardMetrics == null ? List.of() : List.copyOf(guardMetrics);
            requiredSources = requiredSources == null ? Set.of() : Set.copyOf(requiredSources);
            outcomeMapping = outcomeMapping == null ? Map.of() : Map.copyOf(outcomeMapping);
            thresholds = thresholds == null ? Map.of() : Map.copyOf(thresholds);
            mandatorySliceFloors = mandatorySliceFloors == null
                ? List.of() : List.copyOf(mandatorySliceFloors);
        }

        public PolicyDraft(
            TaskType taskType,
            RiskMode riskMode,
            MetricCode primaryMetric,
            List<MetricCode> guardMetrics,
            Set<EvidenceSource> requiredSources,
            Map<String, String> outcomeMapping,
            Map<MetricCode, MetricThreshold> thresholds,
            TechnicalPolicy technicalPolicy,
            StatisticalPolicy statisticalPolicy,
            List<MandatorySliceFloor> mandatorySliceFloors
        ) {
            this(
                taskType, riskMode, primaryMetric, guardMetrics,
                requiredSources, outcomeMapping, thresholds, technicalPolicy,
                statisticalPolicy, mandatorySliceFloors, null
            );
        }

        public PolicyDraft(
            TaskType taskType,
            RiskMode riskMode,
            MetricCode primaryMetric,
            List<MetricCode> guardMetrics,
            Set<EvidenceSource> requiredSources,
            Map<String, String> outcomeMapping,
            Map<MetricCode, MetricThreshold> thresholds,
            TechnicalPolicy technicalPolicy,
            StatisticalPolicy statisticalPolicy
        ) {
            this(
                taskType, riskMode, primaryMetric, guardMetrics,
                requiredSources, outcomeMapping, thresholds, technicalPolicy,
                statisticalPolicy, List.of(), null
            );
        }
    }

    /**
     * An exact frozen sampling stratum whose quality may not be hidden by the
     * fleet-wide aggregate. The threshold and MDE are deliberately repeated in
     * the immutable policy snapshot so replay never reads mutable defaults.
     */
    public record MandatorySliceFloor(
        String sliceCode,
        Set<EvidenceSource> sources,
        MetricCode metric,
        MetricThreshold threshold,
        double minimumDetectableDelta
    ) {
        public MandatorySliceFloor {
            sliceCode = sliceCode == null ? "" : sliceCode.trim();
            if (!sliceCode.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,119}")) {
                throw new IllegalArgumentException(
                    "mandatory sliceCode must be a bounded stratum code"
                );
            }
            sources = sources == null ? Set.of() : Set.copyOf(sources);
            if (sources.isEmpty()) {
                throw new IllegalArgumentException(
                    "mandatory slice must select at least one evidence source"
                );
            }
            Objects.requireNonNull(metric, "mandatory slice metric");
            Objects.requireNonNull(threshold, "mandatory slice threshold");
            if (threshold.metric() != metric) {
                throw new IllegalArgumentException(
                    "mandatory slice threshold metric must match metric"
                );
            }
            if (!Double.isFinite(minimumDetectableDelta)
                || minimumDetectableDelta <= 0
                || minimumDetectableDelta >= 1) {
                throw new IllegalArgumentException(
                    "mandatory slice MDE must be in (0,1)"
                );
            }
        }
    }

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushEvaluatorQualityPolicyPort policies;
    private final ObjectMapper mapper;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final Clock clock;

    @Autowired
    public PushEvaluatorQualityPolicyService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushEvaluatorQualityPolicyPort policies,
        ObjectMapper mapper
    ) {
        this(projects, permissions, policies, mapper, Clock.systemUTC());
    }

    PushEvaluatorQualityPolicyService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushEvaluatorQualityPolicyPort policies,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.projects = projects;
        this.permissions = permissions;
        this.policies = policies;
        this.mapper = mapper;
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
        this.clock = clock;
    }

    public Flux<PushEvaluatorQualityPolicyPort.StoredPolicy> list(
        UUID projectId,
        String evaluatorCode
    ) {
        return projects.requireProjectAccess(projectId)
            .then(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .thenMany(policies.list(projectId, evaluatorCode));
    }

    public Mono<PushEvaluatorQualityPolicyPort.StoredPolicy> createDraft(
        UUID projectId,
        String evaluatorCode,
        PolicyDraft draft,
        String idempotencyKey,
        UUID correlationId
    ) {
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_EVALUATION_POLICY_MANAGE)
                .thenReturn(identity))
            .flatMap(identity -> {
                validateDraft(projectId, evaluatorCode, draft, identity, PolicyStatus.DRAFT);
                JsonNode policy = mapper.valueToTree(draft);
                String requestHash = canonicalizer.sha256(policy);
                var command = new PushEvaluatorQualityPolicyPort.CreateDraft(
                    UUID.randomUUID(), projectId, evaluatorCode, draft.taskType(),
                    draft.riskMode(), draft.primaryMetric(), policy, requestHash,
                    actor(identity), sha256Text(requireIdempotencyKey(idempotencyKey)),
                    requestHash, correlationId == null ? UUID.randomUUID() : correlationId,
                    Instant.now(clock)
                );
                return policies.createDraft(command)
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        CONFLICT,
                        "IDEMPOTENCY_KEY_REUSED_WITH_DIFFERENT_POLICY_DRAFT"
                    )));
            });
    }

    public Mono<PushEvaluatorQualityPolicyPort.StoredPolicy> publish(
        UUID projectId,
        String evaluatorCode,
        long version,
        String ifMatch,
        String idempotencyKey,
        UUID correlationId
    ) {
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_EVALUATION_POLICY_MANAGE)
                .thenReturn(identity))
            .flatMap(identity -> policies.find(projectId, evaluatorCode, version)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    NOT_FOUND, "EVALUATOR_QUALITY_POLICY_NOT_FOUND"
                )))
                .flatMap(stored -> {
                    String expected = normalizeEtag(ifMatch);
                    if (!stored.contentHash().equals(expected)) {
                        return Mono.error(new PushQualityFailure(
                            PRECONDITION_FAILED,
                            "EVALUATOR_QUALITY_POLICY_ETAG_MISMATCH"
                        ));
                    }
                    PolicyDraft draft = mapper.convertValue(stored.policy(), PolicyDraft.class);
                    validateDraft(projectId, evaluatorCode, draft, identity, PolicyStatus.PUBLISHED);
                    String requestHash = canonicalizer.sha256(Map.of(
                        "policyId", stored.id(),
                        "contentHash", stored.contentHash(),
                        "command", "PUBLISH"
                    ));
                    return policies.publish(
                            projectId, evaluatorCode, version, stored.contentHash(),
                            actor(identity), sha256Text(requireIdempotencyKey(idempotencyKey)),
                            requestHash,
                            correlationId == null ? UUID.randomUUID() : correlationId,
                            Instant.now(clock)
                        )
                        .switchIfEmpty(Mono.error(new PushQualityFailure(
                            CONFLICT,
                            "POLICY_PUBLISH_CONFLICT_OR_IDEMPOTENCY_MISMATCH"
                        )));
                }));
    }

    private void validateDraft(
        UUID projectId,
        String evaluatorCode,
        PolicyDraft draft,
        RequestIdentity identity,
        PolicyStatus status
    ) {
        if (status == PolicyStatus.PUBLISHED
            && draft.taskType() != TaskType.BINARY) {
            throw new PushQualityFailure(
                UNPROCESSABLE_ENTITY,
                "POLICY_TASK_TYPE_NOT_IMPLEMENTED_FAIL_CLOSED"
            );
        }
        try {
            if (draft.numericOutcomeMapping() != null
                && draft.taskType() != TaskType.BINARY) {
                throw new IllegalArgumentException(
                    "numeric outcome mapping is only supported by a binary policy"
                );
            }
            String hash = canonicalizer.sha256(draft);
            new QualityPolicyVersion(
                UUID.randomUUID(), projectId, evaluatorCode, 1,
                draft.taskType(), draft.riskMode(), draft.primaryMetric(),
                draft.guardMetrics(), draft.requiredSources(), draft.outcomeMapping(),
                draft.thresholds(), draft.technicalPolicy(), draft.statisticalPolicy(),
                status, hash, actor(identity), Instant.now(clock)
            );
            validateMandatorySlices(draft, status);
        } catch (RuntimeException failure) {
            if (failure instanceof PushQualityFailure typed) throw typed;
            throw new PushQualityFailure(
                UNPROCESSABLE_ENTITY,
                "INVALID_EVALUATOR_QUALITY_POLICY: " + failure.getMessage(),
                failure
            );
        }
    }

    private static void validateMandatorySlices(
        PolicyDraft draft,
        PolicyStatus status
    ) {
        Set<String> unique = new java.util.HashSet<>();
        Set<MetricCode> supported = Set.of(
            MetricCode.ACCURACY, MetricCode.PRECISION, MetricCode.RECALL,
            MetricCode.SPECIFICITY, MetricCode.F1, MetricCode.F_BETA,
            MetricCode.FALSE_POSITIVE_RATE, MetricCode.FALSE_NEGATIVE_RATE,
            MetricCode.FALSE_DISCOVERY_RATE, MetricCode.COVERAGE,
            MetricCode.DECISION_COVERAGE, MetricCode.ABSTAIN_RATE,
            MetricCode.ERROR_RATE, MetricCode.MISSING_RATE
        );
        for (MandatorySliceFloor floor : draft.mandatorySliceFloors()) {
            if (!draft.requiredSources().containsAll(floor.sources())) {
                throw new IllegalArgumentException(
                    "mandatory slice source must be a required source"
                );
            }
            if (!supported.contains(floor.metric())) {
                throw new IllegalArgumentException(
                    "mandatory slice metric is not supported for binary paired evaluation"
                );
            }
            for (EvidenceSource source : floor.sources()) {
                String key = source + ":" + floor.sliceCode() + ":"
                    + floor.metric();
                if (!unique.add(key)) {
                    throw new IllegalArgumentException(
                        "duplicate mandatory slice floor: " + key
                    );
                }
            }
        }
        if (status == PolicyStatus.PUBLISHED
            && draft.taskType() != TaskType.BINARY
            && !draft.mandatorySliceFloors().isEmpty()) {
            throw new IllegalArgumentException(
                "mandatory slice floors are currently supported for binary policies only"
            );
        }
    }

    private static String actor(RequestIdentity identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) {
            return identity.userId().trim();
        }
        if (identity.username() != null && !identity.username().isBlank()) {
            return identity.username().trim();
        }
        throw new PushQualityFailure(
            PushQualityFailure.FailureKind.UNAUTHORIZED,
            "TRUSTED_POLICY_ACTOR_REQUIRED"
        );
    }

    private static String requireIdempotencyKey(String value) {
        if (value == null || value.isBlank() || value.length() < 16 || value.length() > 128) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.BAD_REQUEST,
                "IDEMPOTENCY_KEY_MUST_HAVE_16_TO_128_CHARACTERS"
            );
        }
        return value.trim();
    }

    private static String normalizeEtag(String value) {
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.PRECONDITION_REQUIRED,
                "IF_MATCH_REQUIRED"
            );
        }
        String normalized = value.trim();
        if (normalized.startsWith("W/")) normalized = normalized.substring(2).trim();
        if (normalized.length() >= 2 && normalized.startsWith("\"")
            && normalized.endsWith("\"")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        return normalized;
    }

    public static String sha256Text(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
}
