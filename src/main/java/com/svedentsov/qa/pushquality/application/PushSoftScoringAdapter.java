package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.MissingDataPolicy;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringSettings;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.SoftScore;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.SCORE_DEFINITION_VERSION;

/**
 * The only Push Quality adapter allowed to invoke the shared AgentOps scoring core.
 * Verdicts returned by the generic engine are deliberately ignored: the product
 * verdict is owned by {@link PushEvaluationAggregator}.
 */
@Service
public final class PushSoftScoringAdapter {

    public static final String CLARITY = "clarity";
    public static final String BREVITY = "brevity";
    public static final String TITLE_BODY_CONSISTENCY = "title_body_consistency";
    public static final String TITLE_BODY_COMPLEMENTARITY = "title_body_complementarity";
    public static final String LANGUAGE_STYLE = "language_style";
    public static final String PROFILE_CLAIMS = "claims";
    public static final String PROFILE_LANGUAGE = "language";
    public static final String PROFILE_TONE = "tone";
    public static final String PROFILE_VERIFICATION = "verification";
    public static final String PROFILE_REMEDIATION = "remediation";
    public static final String PROFILE_SCORE_DEFINITION_VERSION =
            "push-profile-soft-score-v1";

    private static final UUID MODEL_VERSION_ID = UUID.nameUUIDFromBytes(
            SCORE_DEFINITION_VERSION.getBytes(StandardCharsets.US_ASCII)
    );
    private static final Set<String> REQUIRED_DIMENSIONS = Set.of(
            CLARITY,
            BREVITY,
            TITLE_BODY_CONSISTENCY,
            TITLE_BODY_COMPLEMENTARITY,
            LANGUAGE_STYLE
    );
    private static final List<String> PROFILE_DIMENSIONS = List.of(
            PROFILE_CLAIMS,
            PROFILE_LANGUAGE,
            PROFILE_TONE,
            PROFILE_VERIFICATION,
            PROFILE_REMEDIATION
    );
    private static final List<ScoringMetricRule> RULES = List.of(
            rule(CLARITY, "Clarity", 25, 10),
            rule(BREVITY, "Brevity", 20, 20),
            rule(TITLE_BODY_CONSISTENCY, "Title/body consistency", 20, 30),
            rule(TITLE_BODY_COMPLEMENTARITY, "Title/body complementarity", 20, 40),
            rule(LANGUAGE_STYLE, "Language and style", 15, 50)
    );
    private static final ScoringSettings SETTINGS = ScoringSettings.builder()
            .normalizationEnabled(true)
            .weightingEnabled(true)
            .missingDataPolicy(MissingDataPolicy.EXCLUDE_AND_REWEIGHT)
            .roundingScale(3)
            .partialImpactFactor(BigDecimal.valueOf(0.5))
            .build();
    private static final ScoreVerdictThresholds THRESHOLDS =
            new ScoreVerdictThresholds(
                    BigDecimal.valueOf(80),
                    BigDecimal.valueOf(65),
                    BigDecimal.ZERO
            );

    private final ScoringEngine scoringEngine;

    public PushSoftScoringAdapter(ScoringEngine scoringEngine) {
        this.scoringEngine = scoringEngine;
    }

    public SoftScore calculate(Map<String, BigDecimal> suppliedDimensions) {
        if (suppliedDimensions == null
                || !suppliedDimensions.keySet().equals(REQUIRED_DIMENSIONS)) {
            throw new IllegalArgumentException(
                    "all Push Quality soft dimensions must be calculated"
            );
        }
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        suppliedDimensions.forEach((code, score) -> {
            if (score == null
                    || score.compareTo(BigDecimal.ZERO) < 0
                    || score.compareTo(BigDecimal.valueOf(100)) > 0) {
                throw new IllegalArgumentException(
                        "soft dimension score must be between 0 and 100"
                );
            }
            values.put(code, score);
        });
        var result = scoringEngine.calculate(
                MODEL_VERSION_ID,
                RULES,
                values,
                THRESHOLDS,
                SETTINGS
        );
        return new SoftScore(result.totalScore(), values, SCORE_DEFINITION_VERSION);
    }

    /** Calculates a managed-profile score with explicit missing-result reweighting. */
    public SoftScore calculateProfile(
            Map<String, BigDecimal> suppliedDimensions,
            Map<String, Integer> configuredWeights
    ) {
        if (suppliedDimensions == null
                || suppliedDimensions.isEmpty()
                || !PROFILE_DIMENSIONS.containsAll(
                suppliedDimensions.keySet()
        )) {
            throw new IllegalArgumentException(
                    "managed profile dimensions are invalid"
            );
        }
        if (configuredWeights == null
                || !configuredWeights.keySet().equals(
                Set.copyOf(PROFILE_DIMENSIONS)
        )
                || configuredWeights.values().stream()
                .anyMatch(weight -> weight == null
                        || weight < 0 || weight > 100)
                || configuredWeights.values().stream()
                .mapToInt(Integer::intValue).sum() != 100) {
            throw new IllegalArgumentException(
                    "managed profile weights must sum to 100"
            );
        }
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        PROFILE_DIMENSIONS.forEach(code -> {
            BigDecimal score = suppliedDimensions.get(code);
            if (score == null) {
                return;
            }
            if (score.compareTo(BigDecimal.ZERO) < 0
                    || score.compareTo(BigDecimal.valueOf(100)) > 0) {
                throw new IllegalArgumentException(
                        "profile dimension score must be between 0 and 100"
                );
            }
            values.put(code, score);
        });
        List<ScoringMetricRule> rules = new java.util.ArrayList<>();
        for (int index = 0; index < PROFILE_DIMENSIONS.size(); index++) {
            String code = PROFILE_DIMENSIONS.get(index);
            rules.add(rule(
                    PROFILE_SCORE_DEFINITION_VERSION,
                    code,
                    code,
                    configuredWeights.get(code),
                    (index + 1) * 10
            ));
        }
        UUID modelVersion = UUID.nameUUIDFromBytes(
                PROFILE_SCORE_DEFINITION_VERSION.getBytes(
                        StandardCharsets.US_ASCII
                )
        );
        var result = scoringEngine.calculate(
                modelVersion,
                rules,
                values,
                THRESHOLDS,
                SETTINGS
        );
        return new SoftScore(
                result.totalScore(),
                values,
                PROFILE_SCORE_DEFINITION_VERSION
        );
    }

    public Set<String> requiredDimensions() {
        return REQUIRED_DIMENSIONS;
    }

    /** Exact ordered weights consumed by the production scoring engine. */
    public Map<String, BigDecimal> dimensionWeights() {
        Map<String, BigDecimal> weights = new LinkedHashMap<>();
        RULES.stream()
                .sorted(java.util.Comparator.comparingInt(
                        ScoringMetricRule::sortOrder
                ))
                .forEach(rule -> weights.put(
                        rule.metricCode(),
                        rule.weightPercent()
                ));
        return java.util.Collections.unmodifiableMap(weights);
    }

    private static ScoringMetricRule rule(
            String code,
            String name,
            int weight,
            int sortOrder
    ) {
        return rule(
                SCORE_DEFINITION_VERSION,
                code,
                name,
                weight,
                sortOrder
        );
    }

    private static ScoringMetricRule rule(
            String definitionVersion,
            String code,
            String name,
            int weight,
            int sortOrder
    ) {
        return ScoringMetricRule.builder()
                .ruleId(UUID.nameUUIDFromBytes(
                        (definitionVersion + ":rule:" + code)
                                .getBytes(StandardCharsets.US_ASCII)
                ))
                .metricId(UUID.nameUUIDFromBytes(
                        (definitionVersion + ":metric:" + code)
                                .getBytes(StandardCharsets.US_ASCII)
                ))
                .metricCode(code)
                .metricName(name)
                .unit("score")
                .direction(MetricDirection.HIGHER_IS_BETTER)
                .weightPercent(BigDecimal.valueOf(weight))
                .minValue(BigDecimal.ZERO)
                .targetValue(BigDecimal.valueOf(100))
                .warnThreshold(BigDecimal.valueOf(65))
                .failThreshold(BigDecimal.ZERO)
                .aggregation("average")
                .normalization("min_max")
                .scenarioTypes(List.of("PUSH_CONTENT_QUALITY"))
                .impactMode("FULL")
                .normalizationEnabled(true)
                .hardGate(false)
                .sortOrder(sortOrder)
                .build();
    }
}
