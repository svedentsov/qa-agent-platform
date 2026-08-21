package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyPort.PublishRecommendedPolicies;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyPort.RecommendedPolicyMutation;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyPort.StoredPolicy;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyService.NumericOutcomeMapping;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyService.PolicyDraft;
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

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_POLICY_MANAGE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.NOT_FOUND;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.PRECONDITION_FAILED;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.PRECONDITION_REQUIRED;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.UNAUTHORIZED;

/**
 * Server-owned, reviewable policy recommendations for an exact all-LLM
 * catalog. No policy is written by {@link #plan}; publication requires an
 * exact plan hash, a trusted policy manager and an explicit confirmation.
 */
@Service
public final class PushGoldenQualityPolicyService {

    public static final String STANDARD_VERSION =
        "push-quality-all-llm-policy-v1";
    public static final String CONFIRMATION =
        "PUBLISH_RECOMMENDED_QUALITY_POLICIES";

    private static final double SCORE_THRESHOLD = 0.75;
    private static final double COVERAGE_FLOOR = 0.95;
    private static final double ABSTAIN_RATE_CEILING = 0.05;
    private static final double MAXIMUM_CI_HALF_WIDTH = 0.05;
    private static final int MINIMUM_CLASS_DENOMINATOR = 60;
    private static final int BOOTSTRAP_REPLICATIONS = 10_000;

    public enum PolicyAction { CREATE, REPLACE, KEEP }

    public record PolicyStandard(
        String version,
        double numericPassThreshold,
        double coverageFloor,
        double decisionCoverageFloor,
        double abstainRateCeiling,
        boolean anyCoverageDropBlocks,
        int minimumPositiveExamples,
        int minimumNegativeExamples,
        double confidenceLevel,
        double maximumCiHalfWidth,
        int bootstrapReplications,
        Map<String, Double> hardTechnicalLimits
    ) {
        public PolicyStandard {
            hardTechnicalLimits = Map.copyOf(hardTechnicalLimits);
        }
    }

    public record PolicyRecommendation(
        String evaluatorCode,
        String label,
        String familyCode,
        UUID evaluatorVersionId,
        int evaluatorVersionNumber,
        RiskMode riskMode,
        MetricCode primaryMetric,
        List<MetricCode> guardMetrics,
        PolicyAction action,
        UUID currentPolicyVersionId,
        String currentPolicyContentHash,
        String recommendedPolicyContentHash
    ) {
        public PolicyRecommendation {
            guardMetrics = List.copyOf(guardMetrics);
        }
    }

    public record PolicyPlan(
        String status,
        UUID projectId,
        UUID profilePublicationId,
        String activeCatalogDigest,
        String policySetHash,
        int evaluatorCount,
        int currentPolicyCount,
        int createCount,
        int replaceCount,
        int keepCount,
        Map<RiskMode, Integer> riskModeCounts,
        PolicyStandard standard,
        List<PolicyRecommendation> recommendations,
        Instant generatedAt
    ) {
        public PolicyPlan {
            riskModeCounts = Map.copyOf(riskModeCounts);
            recommendations = List.copyOf(recommendations);
        }
    }

    public record PolicyPublication(
        UUID projectId,
        UUID profilePublicationId,
        String activeCatalogDigest,
        String policySetHash,
        int evaluatorCount,
        int createdCount,
        int replacedCount,
        int unchangedCount,
        int publishedNowCount,
        List<UUID> publishedPolicyVersionIds,
        Instant publishedAt,
        boolean idempotentReplay
    ) {
        public PolicyPublication {
            publishedPolicyVersionIds = List.copyOf(publishedPolicyVersionIds);
        }
    }

    private record ResolvedRecommendation(
        PushGoldenProgramPort.EvaluatorCandidate candidate,
        StoredPolicy current,
        RiskMode riskMode,
        PolicyDraft policy,
        String contentHash,
        PolicyAction action
    ) {
    }

    private record ResolvedPlan(PolicyPlan view, List<ResolvedRecommendation> rows) {
        private ResolvedPlan {
            rows = List.copyOf(rows);
        }
    }

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenProgramPort programs;
    private final PushEvaluatorQualityPolicyPort policies;
    private final ObjectMapper mapper;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final Clock clock;

    @Autowired
    public PushGoldenQualityPolicyService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenProgramPort programs,
        PushEvaluatorQualityPolicyPort policies,
        ObjectMapper mapper
    ) {
        this(projects, permissions, programs, policies, mapper,
            Clock.systemUTC());
    }

    PushGoldenQualityPolicyService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenProgramPort programs,
        PushEvaluatorQualityPolicyPort policies,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.programs = Objects.requireNonNull(programs, "programs");
        this.policies = Objects.requireNonNull(policies, "policies");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<PolicyPlan> plan(UUID projectId, UUID profilePublicationId) {
        return projects.requireProjectAccess(projectId)
            .then(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .then(resolve(projectId, profilePublicationId))
            .map(ResolvedPlan::view);
    }

    public Mono<PolicyPublication> publish(
        UUID projectId,
        UUID profilePublicationId,
        String ifMatch,
        String confirmation,
        String idempotencyKey,
        UUID correlationId
    ) {
        String expectedSetHash = etag(ifMatch);
        String key = idempotencyKey(idempotencyKey);
        if (!CONFIRMATION.equals(confirmation)) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_POLICY_EXPLICIT_CONFIRMATION_REQUIRED"
            ));
        }
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(
                PUSH_QUALITY_EVALUATION_POLICY_MANAGE
            ).thenReturn(identity))
            .flatMap(identity -> resolve(projectId, profilePublicationId)
                .flatMap(plan -> {
                    if (!plan.view().policySetHash().equals(expectedSetHash)) {
                        return Mono.error(new PushQualityFailure(
                            PRECONDITION_FAILED,
                            "GOLDEN_POLICY_RECOMMENDATION_SET_CHANGED"
                        ));
                    }
                    String actor = actor(identity);
                    Instant now = clock.instant();
                    List<ResolvedRecommendation> changes = plan.rows().stream()
                        .filter(value -> value.action() != PolicyAction.KEEP)
                        .toList();
                    List<RecommendedPolicyMutation> mutations = changes.stream()
                        .map(value -> mutation(
                            projectId, value, key, actor, now
                        ))
                        .toList();
                    String requestHash = canonicalizer.sha256(Map.of(
                        "schemaVersion", STANDARD_VERSION,
                        "projectId", projectId,
                        "profilePublicationId", profilePublicationId,
                        "activeCatalogDigest",
                        plan.view().activeCatalogDigest(),
                        "policySetHash", plan.view().policySetHash()
                    ));
                    return policies.publishRecommended(
                            new PublishRecommendedPolicies(
                                UUID.randomUUID(), projectId, actor,
                                PushEvaluatorQualityPolicyService.sha256Text(key),
                                requestHash,
                                correlationId == null ? UUID.randomUUID()
                                    : correlationId,
                                now, mutations
                            )
                        )
                        .switchIfEmpty(Mono.error(new PushQualityFailure(
                            CONFLICT,
                            "GOLDEN_RECOMMENDED_POLICY_PUBLICATION_CONFLICT"
                        )))
                        .map(result -> new PolicyPublication(
                            projectId, profilePublicationId,
                            plan.view().activeCatalogDigest(),
                            plan.view().policySetHash(),
                            plan.view().evaluatorCount(),
                            plan.view().createCount(),
                            plan.view().replaceCount(),
                            plan.view().keepCount(),
                            result.policies().size(),
                            result.policies().stream()
                                .map(StoredPolicy::id).toList(),
                            result.policies().stream()
                                .map(StoredPolicy::publishedAt)
                                .filter(Objects::nonNull)
                                .max(Comparator.naturalOrder())
                                .orElse(now),
                            result.idempotentReplay()
                        ));
                }));
    }

    private Mono<ResolvedPlan> resolve(
        UUID projectId,
        UUID profilePublicationId
    ) {
        if (profilePublicationId == null) {
            return Mono.error(new PushQualityFailure(
                NOT_FOUND, "GOLDEN_PROFILE_PUBLICATION_NOT_FOUND"
            ));
        }
        return programs.findPublication(projectId, profilePublicationId)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                NOT_FOUND, "GOLDEN_PROFILE_PUBLICATION_NOT_FOUND"
            )))
            .thenMany(programs.listActiveLlmEvaluators(
                projectId, profilePublicationId
            ))
            .sort(Comparator.comparing(
                PushGoldenProgramPort.EvaluatorCandidate::evaluatorCode
            ))
            .collectList()
            .flatMap(candidates -> {
                if (candidates.isEmpty() || candidates.stream().anyMatch(
                    value -> value.productionVersionId() == null
                        || value.productionVersionNumber() == null
                        || value.contentDigest() == null
                        || value.promptDigest() == null
                        || !profileBindingExact(value)
                )) {
                    return Mono.error(new PushQualityFailure(
                        CONFLICT, "GOLDEN_POLICY_PLAN_CATALOG_NOT_READY"
                    ));
                }
                return Flux.fromIterable(candidates)
                    .concatMap(candidate -> policies.findPublished(
                            projectId, candidate.evaluatorCode()
                        )
                        .map(current -> resolveOne(
                            projectId, candidate, current
                        ))
                        .switchIfEmpty(Mono.fromSupplier(() -> resolveOne(
                            projectId, candidate, null
                        ))))
                    .collectList()
                    .map(rows -> assemble(
                        projectId, profilePublicationId, candidates, rows
                    ));
            });
    }

    private ResolvedRecommendation resolveOne(
        UUID projectId,
        PushGoldenProgramPort.EvaluatorCandidate candidate,
        StoredPolicy current
    ) {
        RiskMode riskMode = RiskMode.valueOf(
            PushGoldenProgramService.risk(candidate)
        );
        PolicyDraft policy = recommendedPolicy(candidate.evaluatorCode(), riskMode);
        String hash = canonicalizer.sha256(policy);
        validatePublished(projectId, candidate.evaluatorCode(), riskMode,
            policy, hash);
        PolicyAction action = current == null
            ? PolicyAction.CREATE
            : current.contentHash().equals(hash)
                ? PolicyAction.KEEP : PolicyAction.REPLACE;
        return new ResolvedRecommendation(
            candidate, current, riskMode, policy, hash, action
        );
    }

    private ResolvedPlan assemble(
        UUID projectId,
        UUID profilePublicationId,
        List<PushGoldenProgramPort.EvaluatorCandidate> candidates,
        List<ResolvedRecommendation> rows
    ) {
        String catalogDigest = PushGoldenProgramService.catalogDigest(candidates);
        List<Map<String, Object>> policyIdentities = rows.stream()
            .map(value -> {
                Map<String, Object> identity = new LinkedHashMap<>();
                identity.put("evaluatorCode", value.candidate().evaluatorCode());
                identity.put("evaluatorVersionId",
                    value.candidate().productionVersionId());
                identity.put("evaluatorVersionNumber",
                    value.candidate().productionVersionNumber());
                identity.put("recommendedPolicyContentHash", value.contentHash());
                identity.put("currentPolicyVersionId", value.current() == null
                    ? null : value.current().id());
                identity.put("currentPolicyContentHash", value.current() == null
                    ? null : value.current().contentHash());
                identity.put("action", value.action());
                return identity;
            }).toList();
        String setHash = canonicalizer.sha256(Map.of(
            "schemaVersion", STANDARD_VERSION,
            "projectId", projectId,
            "profilePublicationId", profilePublicationId,
            "activeCatalogDigest", catalogDigest,
            "policies", policyIdentities
        ));
        EnumMap<RiskMode, Integer> riskCounts = new EnumMap<>(RiskMode.class);
        for (RiskMode mode : RiskMode.values()) riskCounts.put(mode, 0);
        rows.forEach(value -> riskCounts.compute(
            value.riskMode(), (ignored, count) -> count + 1
        ));
        List<PolicyRecommendation> views = rows.stream()
            .map(value -> new PolicyRecommendation(
                value.candidate().evaluatorCode(), value.candidate().label(),
                value.candidate().familyCode(),
                value.candidate().productionVersionId(),
                value.candidate().productionVersionNumber(), value.riskMode(),
                value.policy().primaryMetric(), value.policy().guardMetrics(),
                value.action(), value.current() == null
                    ? null : value.current().id(),
                value.current() == null
                    ? null : value.current().contentHash(),
                value.contentHash()
            )).toList();
        int create = count(rows, PolicyAction.CREATE);
        int replace = count(rows, PolicyAction.REPLACE);
        int keep = count(rows, PolicyAction.KEEP);
        PolicyPlan view = new PolicyPlan(
            "READY_TO_PUBLISH", projectId, profilePublicationId,
            catalogDigest, setHash, rows.size(), rows.size() - create,
            create, replace, keep, riskCounts, standard(), views,
            clock.instant()
        );
        return new ResolvedPlan(view, rows);
    }

    private RecommendedPolicyMutation mutation(
        UUID projectId,
        ResolvedRecommendation value,
        String idempotencyKey,
        String actor,
        Instant now
    ) {
        StoredPolicy current = value.current();
        String code = value.candidate().evaluatorCode();
        String publishHash = canonicalizer.sha256(Map.of(
            "schemaVersion", STANDARD_VERSION,
            "projectId", projectId,
            "evaluatorCode", code,
            "policyContentHash", value.contentHash(),
            "actor", actor,
            "command", "PUBLISH_RECOMMENDED_POLICY"
        ));
        return new RecommendedPolicyMutation(
            UUID.randomUUID(), code, value.policy().taskType(),
            value.policy().riskMode(), value.policy().primaryMetric(),
            mapper.valueToTree(value.policy()), value.contentHash(),
            current == null ? null : current.id(),
            current == null ? null : current.contentHash(),
            PushEvaluatorQualityPolicyService.sha256Text(
                idempotencyKey + ":draft:" + code
            ),
            PushEvaluatorQualityPolicyService.sha256Text(
                idempotencyKey + ":publish:" + code
            ),
            publishHash
        );
    }

    static PolicyDraft recommendedPolicy(String evaluatorCode, RiskMode mode) {
        Objects.requireNonNull(evaluatorCode, "evaluatorCode");
        Objects.requireNonNull(mode, "mode");
        MetricCode primary = mode == RiskMode.BALANCED
            ? MetricCode.F1 : MetricCode.F_BETA;
        List<MetricCode> guards = new ArrayList<>(List.of(
            MetricCode.ACCURACY,
            MetricCode.PRECISION,
            MetricCode.RECALL,
            MetricCode.FALSE_POSITIVE_RATE,
            MetricCode.FALSE_NEGATIVE_RATE
        ));
        if (primary != MetricCode.F1) guards.addFirst(MetricCode.F1);

        LinkedHashMap<MetricCode, MetricThreshold> thresholds =
            new LinkedHashMap<>();
        thresholds.put(primary, threshold(primary, 0.80));
        for (MetricCode metric : guards) {
            thresholds.put(metric, threshold(metric, floor(metric, mode)));
        }
        LinkedHashMap<MetricCode, Double> deltas = new LinkedHashMap<>();
        thresholds.keySet().forEach(metric -> deltas.put(metric, 0.05));

        Map<String, String> outcomeMapping = new LinkedHashMap<>();
        outcomeMapping.put("PASS", "NEGATIVE");
        outcomeMapping.put("WARN", "POSITIVE");
        outcomeMapping.put("REVIEW", "POSITIVE");
        outcomeMapping.put("BLOCK", "POSITIVE");
        outcomeMapping.put("ABSTAIN", "ABSTAINED");
        outcomeMapping.put("COMPLIANT", "NEGATIVE");
        outcomeMapping.put("MINOR_DEVIATION", "POSITIVE");
        outcomeMapping.put("MAJOR_DEVIATION", "POSITIVE");
        outcomeMapping.put("VIOLATION", "POSITIVE");

        return new PolicyDraft(
            TaskType.BINARY, mode, primary, guards,
            Set.of(EvidenceSource.GOLDEN, EvidenceSource.PRODUCTION),
            outcomeMapping, thresholds,
            new TechnicalPolicy(
                COVERAGE_FLOOR, COVERAGE_FLOOR, ABSTAIN_RATE_CEILING,
                0.0, 0.0, 0.0, 0, 0,
                Map.of(
                    MetricCode.LATENCY_P95_MS, 120_000.0,
                    MetricCode.TOTAL_TOKENS, 16_384.0,
                    MetricCode.COST, 10.0
                ),
                true
            ),
            new StatisticalPolicy(
                0.05, 0.95, 0.80, BOOTSTRAP_REPLICATIONS,
                deterministicSeed(evaluatorCode), 0.80,
                MAXIMUM_CI_HALF_WIDTH, deltas
            ),
            List.of(),
            new NumericOutcomeMapping(
                SCORE_THRESHOLD, "POSITIVE", "NEGATIVE"
            )
        );
    }

    private static MetricThreshold threshold(
        MetricCode metric,
        double floor
    ) {
        return new MetricThreshold(
            metric, floor, 0.03, 0.03, 0.03,
            MAXIMUM_CI_HALF_WIDTH,
            MINIMUM_CLASS_DENOMINATOR,
            MINIMUM_CLASS_DENOMINATOR
        );
    }

    private static double floor(MetricCode metric, RiskMode mode) {
        return switch (metric) {
            case FALSE_NEGATIVE_RATE -> mode == RiskMode.FN_SENSITIVE
                ? 0.10 : 0.20;
            case FALSE_POSITIVE_RATE -> mode == RiskMode.FP_SENSITIVE
                ? 0.10 : 0.20;
            case RECALL -> mode == RiskMode.FN_SENSITIVE ? 0.90 : 0.80;
            case PRECISION -> mode == RiskMode.FP_SENSITIVE ? 0.90 : 0.80;
            default -> 0.80;
        };
    }

    private static long deterministicSeed(String evaluatorCode) {
        String hash = PushEvaluatorQualityPolicyService.sha256Text(
            STANDARD_VERSION + ":" + evaluatorCode
        );
        return Long.parseLong(hash.substring(0, 15), 16);
    }

    private void validatePublished(
        UUID projectId,
        String evaluatorCode,
        RiskMode riskMode,
        PolicyDraft policy,
        String hash
    ) {
        new QualityPolicyVersion(
            UUID.randomUUID(), projectId, evaluatorCode, 1,
            TaskType.BINARY, riskMode, policy.primaryMetric(),
            policy.guardMetrics(), policy.requiredSources(),
            policy.outcomeMapping(), policy.thresholds(),
            policy.technicalPolicy(), policy.statisticalPolicy(),
            PolicyStatus.PUBLISHED, hash, "golden-policy-recommender",
            clock.instant()
        );
    }

    private static PolicyStandard standard() {
        return new PolicyStandard(
            STANDARD_VERSION, SCORE_THRESHOLD, COVERAGE_FLOOR,
            COVERAGE_FLOOR, ABSTAIN_RATE_CEILING, true,
            MINIMUM_CLASS_DENOMINATOR, MINIMUM_CLASS_DENOMINATOR,
            0.95, MAXIMUM_CI_HALF_WIDTH, BOOTSTRAP_REPLICATIONS,
            Map.of(
                "latencyP95Ms", 120_000.0,
                "totalTokens", 16_384.0,
                "cost", 10.0
            )
        );
    }

    private static int count(
        List<ResolvedRecommendation> values,
        PolicyAction action
    ) {
        return (int) values.stream()
            .filter(value -> value.action() == action).count();
    }

    private static boolean profileBindingExact(
        PushGoldenProgramPort.EvaluatorCandidate candidate
    ) {
        return candidate.productionVersionId() != null
            && candidate.profileBinding() != null
            && candidate.productionVersionId().toString().equals(
                candidate.profileBinding().path("evaluatorVersionId").asText()
            );
    }

    private static String actor(RequestIdentity identity) {
        if (identity == null || !identity.trustedForWorkflow()) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "TRUSTED_POLICY_ACTOR_REQUIRED"
            );
        }
        String value = identity.userId() == null
            ? identity.username() : identity.userId();
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "TRUSTED_POLICY_ACTOR_REQUIRED"
            );
        }
        return value.trim();
    }

    private static String idempotencyKey(String value) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.length() < 16 || normalized.length() > 128) {
            throw new PushQualityFailure(
                BAD_REQUEST,
                "IDEMPOTENCY_KEY_MUST_HAVE_16_TO_128_CHARACTERS"
            );
        }
        return normalized;
    }

    private static String etag(String value) {
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                PRECONDITION_REQUIRED, "IF_MATCH_REQUIRED"
            );
        }
        String normalized = value.trim();
        if (normalized.startsWith("W/")) {
            throw new PushQualityFailure(
                BAD_REQUEST, "WEAK_IF_MATCH_NOT_SUPPORTED"
            );
        }
        if (normalized.length() >= 2 && normalized.startsWith("\"")
            && normalized.endsWith("\"")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        if (!normalized.matches("^[0-9a-f]{64}$")) {
            throw new PushQualityFailure(
                BAD_REQUEST, "IF_MATCH_POLICY_SET_HASH_INVALID"
            );
        }
        return normalized;
    }
}
