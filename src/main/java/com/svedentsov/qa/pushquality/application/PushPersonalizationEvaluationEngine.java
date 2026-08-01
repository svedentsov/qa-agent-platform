package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ActionMetadata;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .BanditActionModel;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .BanditPolicy;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .DecisionAction;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .Experiment;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ExperimentArm;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PersonalizationAction;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PersonalizationDecision;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PolicyKind;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .RelevanceAssessment;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .RelevanceObservation;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .RelevanceStatus;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ReportStatus;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ShuffleDiagnostic;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ShuffleTestReport;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .UserContextPayload;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .UserContextSnapshot;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain
        .PushPersonalizationContracts.DECISION_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushPersonalizationContracts.NO_SEND_ACTION_REF;
import static com.svedentsov.qa.pushquality.domain
        .PushPersonalizationContracts.RELEVANCE_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushPersonalizationContracts.SHUFFLE_TEST_VERSION;

/**
 * Deterministic relevance, randomized assignment and guarded bandit selection.
 */
@Component
public final class PushPersonalizationEvaluationEngine {

    private static final int PROBABILITY_SCALE = 12;
    private static final int MINIMUM_SHUFFLE_SAMPLE = 20;

    public RelevanceAssessment assess(
            UserContextPayload context,
            ActionMetadata action
    ) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(action, "action");

        List<String> reasons = new ArrayList<>();
        if (context.marketingSuppressed()) {
            return relevance(
                    RelevanceStatus.INELIGIBLE,
                    0,
                    List.of("MARKETING_SUPPRESSED"),
                    0,
                    0,
                    0
            );
        }
        if (!context.hasRelevanceSignal()) {
            return relevance(
                    RelevanceStatus.NOT_EVALUATED,
                    0,
                    List.of("USER_CONTEXT_SIGNAL_MISSING"),
                    0,
                    0,
                    0
            );
        }

        boolean localeMatch = action.locale() == null
                || sameLanguage(context.locale(), action.locale());
        if (!localeMatch) {
            reasons.add("LOCALE_MISMATCH");
        } else {
            reasons.add("LOCALE_MATCH");
        }

        Set<String> segments = new HashSet<>(context.segmentCodes());
        int audienceMatches = intersectionSize(
                segments,
                action.audienceCodes()
        );
        boolean audienceMatch = action.audienceCodes().isEmpty()
                || audienceMatches > 0;
        reasons.add(audienceMatch
                ? "AUDIENCE_MATCH"
                : "AUDIENCE_MISMATCH");

        Set<String> eligibility =
                new HashSet<>(context.eligibilityCodes());
        int eligibilityMatches = intersectionSize(
                eligibility,
                action.requiredEligibilityCodes()
        );
        boolean eligibilityMatch = eligibility.containsAll(
                action.requiredEligibilityCodes()
        );
        reasons.add(eligibilityMatch
                ? "ELIGIBILITY_MATCH"
                : "ELIGIBILITY_MISMATCH");

        Set<String> interests = new HashSet<>(context.interestCodes());
        interests.addAll(context.recentEventCodes());
        int topicMatches = intersectionSize(
                interests,
                action.topicCodes()
        );
        if (action.topicCodes().isEmpty()) {
            reasons.add("TOPIC_NOT_REQUIRED");
        } else if (topicMatches > 0) {
            reasons.add("TOPIC_MATCH");
        } else {
            reasons.add("TOPIC_MATCH_MISSING");
        }

        int score = 0;
        if (localeMatch) {
            score += 15;
        }
        if (audienceMatch) {
            score += 20;
        }
        if (eligibilityMatch) {
            score += 15;
        }
        if (action.topicCodes().isEmpty()) {
            score += 25;
        } else {
            score += (int) Math.round(
                    50.0 * topicMatches / action.topicCodes().size()
            );
        }
        score += numericAffinity(context, action);
        score = Math.min(100, Math.max(0, score));

        RelevanceStatus status = localeMatch
                && audienceMatch
                && eligibilityMatch
                ? RelevanceStatus.ELIGIBLE
                : RelevanceStatus.INELIGIBLE;
        return relevance(
                status,
                score,
                reasons,
                topicMatches,
                audienceMatches,
                eligibilityMatches
        );
    }

    public PersonalizationDecision decide(
            UUID decisionId,
            UserContextSnapshot context,
            Experiment experiment,
            Map<UUID, PersonalizationAction> actions,
            BanditPolicy banditPolicy,
            String idempotencyKeyHash,
            Instant decidedAt
    ) {
        Objects.requireNonNull(decisionId, "decisionId");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(experiment, "experiment");
        Objects.requireNonNull(actions, "actions");
        Objects.requireNonNull(decidedAt, "decidedAt");
        if (!context.projectId().equals(experiment.projectId())) {
            throw new IllegalArgumentException(
                    "Context and experiment project mismatch"
            );
        }
        if (!context.effectiveAt(decidedAt)) {
            throw new IllegalArgumentException(
                    "User context snapshot is expired"
            );
        }
        if (!experiment.effectiveAt(decidedAt)) {
            throw new IllegalArgumentException(
                    "Experiment is not effective"
            );
        }
        validateActions(experiment, actions);

        List<Candidate> candidates = candidates(
                context,
                experiment,
                actions
        );
        PolicyDistribution distribution = banditPolicy == null
                ? randomizedDistribution(experiment, candidates)
                : banditDistribution(
                        experiment,
                        context,
                        candidates,
                        banditPolicy
                );
        Candidate selected = select(
                candidates,
                distribution.propensities(),
                stableUnitInterval(
                        context.subjectKeyHash(),
                        experiment.id().toString(),
                        Integer.toString(experiment.version()),
                        distribution.policyVersion()
                )
        );
        List<DecisionAction> loggedActions = loggedActions(
                candidates,
                distribution.propensities()
        );
        ShuffleDiagnostic diagnostic = diagnostic(candidates, selected);
        return new PersonalizationDecision(
                decisionId,
                experiment.projectId(),
                context.id(),
                experiment.id(),
                selected.arm().actionId(),
                selected.actionRef(),
                selected.arm().armCode(),
                selected.arm().noSend(),
                distribution.propensities().get(
                        selected.arm().armCode()
                ),
                distribution.kind(),
                distribution.policyVersion(),
                loggedActions,
                diagnostic,
                idempotencyKeyHash,
                decidedAt
        );
    }

    public ShuffleTestReport shuffleTest(
            List<RelevanceObservation> observations,
            int permutations,
            long seed,
            Instant generatedAt
    ) {
        List<RelevanceObservation> samples = List.copyOf(
                observations == null ? List.of() : observations
        );
        if (permutations < 100 || permutations > 10_000) {
            throw new IllegalArgumentException(
                    "permutations must be between 100 and 10000"
            );
        }
        if (samples.size() < MINIMUM_SHUFFLE_SAMPLE) {
            return new ShuffleTestReport(
                    SHUFFLE_TEST_VERSION,
                    ReportStatus.INSUFFICIENT_DATA,
                    samples.size(),
                    permutations,
                    null,
                    null,
                    null,
                    BigDecimal.ONE,
                    List.of("MINIMUM_20_MATCHED_OBSERVATIONS_REQUIRED"),
                    generatedAt
            );
        }

        double observed = samples.stream()
                .mapToInt(sample -> assess(
                        sample.context(),
                        sample.action()
                ).score())
                .average()
                .orElse(0.0);
        List<ActionMetadata> actions = samples.stream()
                .map(RelevanceObservation::action)
                .toList();
        int[] order = new int[samples.size()];
        for (int index = 0; index < order.length; index++) {
            order[index] = index;
        }
        Random random = new Random(seed);
        double shuffledSum = 0.0;
        int atLeastObserved = 0;
        for (int permutation = 0;
                permutation < permutations;
                permutation++) {
            shuffle(order, random);
            double shuffled = 0.0;
            for (int index = 0; index < samples.size(); index++) {
                shuffled += assess(
                        samples.get(index).context(),
                        actions.get(order[index])
                ).score();
            }
            shuffled /= samples.size();
            shuffledSum += shuffled;
            if (shuffled >= observed) {
                atLeastObserved++;
            }
        }
        double shuffledMean = shuffledSum / permutations;
        BigDecimal pValue = decimal(
                (atLeastObserved + 1.0) / (permutations + 1.0)
        );
        return new ShuffleTestReport(
                SHUFFLE_TEST_VERSION,
                ReportStatus.READY,
                samples.size(),
                permutations,
                decimal(observed),
                decimal(shuffledMean),
                decimal(observed - shuffledMean),
                pValue,
                List.of(),
                generatedAt
        );
    }

    private List<Candidate> candidates(
            UserContextSnapshot context,
            Experiment experiment,
            Map<UUID, PersonalizationAction> actions
    ) {
        List<Candidate> result = new ArrayList<>();
        for (ExperimentArm arm : experiment.payload().arms()) {
            if (arm.noSend()) {
                result.add(new Candidate(
                        arm,
                        null,
                        NO_SEND_ACTION_REF,
                        relevance(
                                RelevanceStatus.ELIGIBLE,
                                0,
                                List.of("NO_SEND_HOLDOUT"),
                                0,
                                0,
                                0
                        ),
                        true
                ));
                continue;
            }
            PersonalizationAction action = actions.get(arm.actionId());
            RelevanceAssessment assessment = assess(
                    context.payload(),
                    action.metadata()
            );
            boolean eligible = assessment.status()
                    == RelevanceStatus.ELIGIBLE
                    && assessment.score()
                    >= experiment.payload().minimumRelevanceScore();
            if (!eligible
                    && assessment.status() == RelevanceStatus.ELIGIBLE) {
                List<String> reasons =
                        new ArrayList<>(assessment.reasonCodes());
                reasons.add("MINIMUM_RELEVANCE_NOT_MET");
                assessment = relevance(
                        RelevanceStatus.INELIGIBLE,
                        assessment.score(),
                        reasons,
                        assessment.matchedTopicCount(),
                        assessment.matchedAudienceCount(),
                        assessment.matchedEligibilityCount()
                );
            }
            result.add(new Candidate(
                    arm,
                    action,
                    action.actionRef(),
                    assessment,
                    eligible
            ));
        }
        return List.copyOf(result);
    }

    private static PolicyDistribution randomizedDistribution(
            Experiment experiment,
            List<Candidate> candidates
    ) {
        Map<String, BigDecimal> raw = new LinkedHashMap<>();
        for (Candidate candidate : candidates) {
            raw.put(
                    candidate.arm().armCode(),
                    candidate.eligible()
                            ? BigDecimal.valueOf(
                            candidate.arm().allocationBasisPoints()
                    )
                            : BigDecimal.ZERO
            );
        }
        return new PolicyDistribution(
                PolicyKind.RANDOMIZED_EXPERIMENT,
                DECISION_VERSION + ":experiment:"
                        + experiment.payloadHash(),
                normalize(candidates, raw)
        );
    }

    private static PolicyDistribution banditDistribution(
            Experiment experiment,
            UserContextSnapshot context,
            List<Candidate> candidates,
            BanditPolicy policy
    ) {
        if (!policy.projectId().equals(experiment.projectId())
                || !policy.experimentId().equals(experiment.id())) {
            throw new IllegalArgumentException(
                    "Bandit policy binding mismatch"
            );
        }
        Map<UUID, BanditActionModel> models = new HashMap<>();
        policy.payload().actionModels().forEach(
                model -> models.put(model.actionId(), model)
        );
        Map<String, BigDecimal> raw = new LinkedHashMap<>();
        double temperature = policy.payload().temperature().doubleValue();
        double minimum = policy.payload()
                .minimumActionProbability()
                .doubleValue();
        int eligible = (int) candidates.stream()
                .filter(Candidate::eligible)
                .count();
        double remaining = 1.0 - minimum * eligible;
        if (remaining <= 0.0) {
            throw new IllegalArgumentException(
                    "Bandit minimum probability is unsafe"
            );
        }
        Map<String, Double> exponential = new LinkedHashMap<>();
        double max = Double.NEGATIVE_INFINITY;
        for (Candidate candidate : candidates) {
            if (!candidate.eligible()) {
                continue;
            }
            double score = candidate.arm().noSend()
                    ? 0.0
                    : banditScore(
                            context.payload(),
                            candidate,
                            models.get(candidate.arm().actionId()),
                            policy
                    );
            max = Math.max(max, score / temperature);
            exponential.put(candidate.arm().armCode(), score / temperature);
        }
        double total = 0.0;
        for (Map.Entry<String, Double> entry :
                exponential.entrySet()) {
            double value = Math.exp(entry.getValue() - max);
            entry.setValue(value);
            total += value;
        }
        for (Candidate candidate : candidates) {
            if (!candidate.eligible()) {
                raw.put(candidate.arm().armCode(), BigDecimal.ZERO);
                continue;
            }
            double softmax = exponential.get(
                    candidate.arm().armCode()
            ) / total;
            raw.put(
                    candidate.arm().armCode(),
                    decimal(minimum + remaining * softmax)
            );
        }
        return new PolicyDistribution(
                PolicyKind.CONTEXTUAL_BANDIT,
                policy.payload().policyVersion()
                        + ':' + policy.payloadHash(),
                normalize(candidates, raw)
        );
    }

    private static double banditScore(
            UserContextPayload context,
            Candidate candidate,
            BanditActionModel model,
            BanditPolicy policy
    ) {
        if (model == null) {
            throw new IllegalArgumentException(
                    "Bandit policy has no model for eligible action"
            );
        }
        double score = model.intercept().doubleValue();
        for (Map.Entry<String, BigDecimal> weight :
                model.featureWeights().entrySet()) {
            BigDecimal feature = context.numericFeatures()
                    .getOrDefault(weight.getKey(), BigDecimal.ZERO);
            score += weight.getValue().doubleValue()
                    * feature.doubleValue();
        }
        score += policy.payload().explorationAlpha().doubleValue()
                * model.uncertainty().doubleValue();
        score += candidate.relevance().score() / 100.0;
        return Math.max(-700.0, Math.min(700.0, score));
    }

    private static Map<String, BigDecimal> normalize(
            List<Candidate> candidates,
            Map<String, BigDecimal> raw
    ) {
        BigDecimal total = candidates.stream()
                .filter(Candidate::eligible)
                .map(candidate -> raw.get(candidate.arm().armCode()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (total.signum() <= 0) {
            throw new IllegalStateException(
                    "At least one action must remain eligible"
            );
        }
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        List<Candidate> eligible = candidates.stream()
                .filter(Candidate::eligible)
                .toList();
        BigDecimal assigned = BigDecimal.ZERO;
        for (int index = 0; index < candidates.size(); index++) {
            Candidate candidate = candidates.get(index);
            if (!candidate.eligible()) {
                result.put(candidate.arm().armCode(), BigDecimal.ZERO);
                continue;
            }
            boolean last = candidate == eligible.getLast();
            BigDecimal value = last
                    ? BigDecimal.ONE.subtract(assigned)
                    : raw.get(candidate.arm().armCode())
                    .divide(
                            total,
                            PROBABILITY_SCALE,
                            RoundingMode.HALF_EVEN
                    );
            assigned = assigned.add(value);
            result.put(
                    candidate.arm().armCode(),
                    value.stripTrailingZeros()
            );
        }
        return Map.copyOf(result);
    }

    private static Candidate select(
            List<Candidate> candidates,
            Map<String, BigDecimal> propensities,
            double assignment
    ) {
        BigDecimal point = BigDecimal.valueOf(assignment);
        BigDecimal cumulative = BigDecimal.ZERO;
        Candidate last = null;
        for (Candidate candidate : candidates) {
            if (!candidate.eligible()) {
                continue;
            }
            last = candidate;
            cumulative = cumulative.add(
                    propensities.get(candidate.arm().armCode())
            );
            if (point.compareTo(cumulative) < 0) {
                return candidate;
            }
        }
        if (last == null) {
            throw new IllegalStateException("No eligible action");
        }
        return last;
    }

    private static List<DecisionAction> loggedActions(
            List<Candidate> candidates,
            Map<String, BigDecimal> propensities
    ) {
        return candidates.stream()
                .map(candidate -> new DecisionAction(
                        candidate.arm().armCode(),
                        candidate.arm().actionId(),
                        candidate.actionRef(),
                        candidate.arm().noSend(),
                        candidate.eligible(),
                        candidate.relevance(),
                        propensities.get(candidate.arm().armCode())
                ))
                .toList();
    }

    private static ShuffleDiagnostic diagnostic(
            List<Candidate> candidates,
            Candidate selected
    ) {
        List<Candidate> send = candidates.stream()
                .filter(Candidate::eligible)
                .filter(candidate -> !candidate.arm().noSend())
                .sorted(Comparator
                        .comparingInt((Candidate value) ->
                                value.relevance().score())
                        .reversed()
                        .thenComparing(value ->
                                value.arm().armCode()))
                .toList();
        if (selected.arm().noSend() || send.isEmpty()) {
            return new ShuffleDiagnostic(
                    SHUFFLE_TEST_VERSION,
                    send.size(),
                    0,
                    BigDecimal.ZERO
            );
        }
        int rank = send.indexOf(selected) + 1;
        BigDecimal percentile = BigDecimal.valueOf(
                (double) (send.size() - rank + 1) / send.size()
        ).setScale(PROBABILITY_SCALE, RoundingMode.HALF_EVEN)
                .stripTrailingZeros();
        return new ShuffleDiagnostic(
                SHUFFLE_TEST_VERSION,
                send.size(),
                rank,
                percentile
        );
    }

    private static void validateActions(
            Experiment experiment,
            Map<UUID, PersonalizationAction> actions
    ) {
        Set<UUID> expected = experiment.payload().arms().stream()
                .map(ExperimentArm::actionId)
                .filter(Objects::nonNull)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        if (!actions.keySet().equals(expected)) {
            throw new IllegalArgumentException(
                    "Experiment action snapshot is incomplete"
            );
        }
        if (actions.values().stream().anyMatch(
                action -> !action.projectId().equals(
                        experiment.projectId()
                )
        )) {
            throw new IllegalArgumentException(
                    "Experiment action project mismatch"
            );
        }
    }

    private static int numericAffinity(
            UserContextPayload context,
            ActionMetadata action
    ) {
        if (action.numericContextWeights().isEmpty()) {
            return 0;
        }
        double raw = 0.0;
        double normalization = 0.0;
        for (Map.Entry<String, BigDecimal> weight :
                action.numericContextWeights().entrySet()) {
            BigDecimal feature = context.numericFeatures()
                    .get(weight.getKey());
            if (feature == null) {
                continue;
            }
            raw += feature.doubleValue()
                    * weight.getValue().doubleValue();
            normalization += Math.abs(
                    weight.getValue().doubleValue()
            );
        }
        if (normalization == 0.0) {
            return 0;
        }
        double normalized = Math.tanh(raw / normalization);
        return (int) Math.round(Math.max(0.0, normalized) * 25.0);
    }

    private static int intersectionSize(
            Set<String> left,
            List<String> right
    ) {
        return (int) right.stream().filter(left::contains).count();
    }

    private static boolean sameLanguage(String left, String right) {
        if (right == null) {
            return true;
        }
        if (left == null) {
            return false;
        }
        String leftLanguage = left.split("-", 2)[0]
                .toLowerCase(Locale.ROOT);
        String rightLanguage = right.split("-", 2)[0]
                .toLowerCase(Locale.ROOT);
        return leftLanguage.equals(rightLanguage);
    }

    private static RelevanceAssessment relevance(
            RelevanceStatus status,
            int score,
            List<String> reasons,
            int topics,
            int audiences,
            int eligibility
    ) {
        return new RelevanceAssessment(
                RELEVANCE_VERSION,
                status,
                score,
                reasons,
                topics,
                audiences,
                eligibility
        );
    }

    private static double stableUnitInterval(String... values) {
        byte[] digest = digest(values);
        long positive = ByteBuffer.wrap(digest)
                .getLong() & Long.MAX_VALUE;
        return positive / (double) Long.MAX_VALUE;
    }

    private static byte[] digest(String... values) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String value : values) {
                byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(Integer.BYTES)
                        .putInt(bytes.length)
                        .array());
                digest.update(bytes);
            }
            return digest.digest();
        } catch (Exception error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value)
                .setScale(PROBABILITY_SCALE, RoundingMode.HALF_EVEN)
                .stripTrailingZeros();
    }

    private static void shuffle(int[] order, Random random) {
        for (int index = order.length - 1; index > 0; index--) {
            int replacement = random.nextInt(index + 1);
            int value = order[index];
            order[index] = order[replacement];
            order[replacement] = value;
        }
    }

    private record Candidate(
            ExperimentArm arm,
            PersonalizationAction action,
            String actionRef,
            RelevanceAssessment relevance,
            boolean eligible
    ) {
    }

    private record PolicyDistribution(
            PolicyKind kind,
            String policyVersion,
            Map<String, BigDecimal> propensities
    ) {
    }
}
