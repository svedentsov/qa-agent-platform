package com.svedentsov.qa.agent.feedback.domain;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.Toolbox;
import com.svedentsov.qa.agent.feedback.tools.FeedbackClusterer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * L2 tool agent for thematic feedback clustering and explicit feedback-signal aggregation.
 */
@Slf4j
@Component
@Toolbox(
        name = "FeedbackAnalysisTools",
        description = "Инструменты для анализа и кластеризации обратной связи."
)
@AgentMetadata(
        level = AgentLevel.L2,
        category = AgentCategory.ANALYTICS,
        tags = {"feedback", "clustering", "analysis"}
)
@RequiredArgsConstructor
public class UserFeedbackClustererAgent implements ToolAgent {

    public static final String FEEDBACK_ITEMS_KEY = "feedbackItems";
    public static final String NUM_CLUSTERS_KEY = "numClusters";
    public static final String MIN_CLUSTER_SIZE_KEY = "minClusterSize";

    private final FeedbackClusterer feedbackClusterer;

    @Override
    public String getName() {
        return "user-feedback-clusterer";
    }

    @Override
    public String getDescription() {
        return "Анализирует и кластеризует сырую пользовательскую обратную связь по темам.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        Object value = context.payload().get(FEEDBACK_ITEMS_KEY);
        return value instanceof List<?> items && !items.isEmpty();
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.defer(() -> {
                    Map<String, Object> payload = context.payload();
                    List<Map<String, Object>> feedbackItems = feedbackItems(payload.get(FEEDBACK_ITEMS_KEY));
                    if (feedbackItems.isEmpty()) {
                        throw new IllegalArgumentException(
                                "feedbackItems must contain at least one feedback record"
                        );
                    }

                    int numClusters = integerValue(payload.get(NUM_CLUSTERS_KEY), 5);
                    int minClusterSize = integerValue(
                            payload.get(MIN_CLUSTER_SIZE_KEY),
                            defaultMinClusterSize(feedbackItems)
                    );
                    Map<String, Object> metricSignals = feedbackMetricSignals(feedbackItems);

                    log.info("UserFeedbackClustererAgent: clustering {} feedback records", feedbackItems.size());
                    return feedbackClusterer.cluster(feedbackItems, numClusters, minClusterSize)
                            .map(report -> {
                                String summary = String.format(
                                        "Кластеризация завершена: %d кластеров, топ темы: %s",
                                        report.getClusters().size(),
                                        String.join(", ", report.getTopThemes().subList(
                                                0,
                                                Math.min(3, report.getTopThemes().size())
                                        ))
                                );

                                Map<String, Object> details = new LinkedHashMap<>(metricSignals);
                                details.put("feedbackMetricSignalCodes", List.copyOf(metricSignals.keySet()));
                                details.put(
                                        "feedbackMetricEvidencePolicy",
                                        "explicit_fields_only_missing_fields_are_no_data"
                                );
                                details.put("clusterCount", report.getClusters().size());
                                details.put("clusters", report.getClusters());
                                details.put("topThemes", report.getTopThemes());
                                details.put("outliers", report.getOutliers());
                                return new AgentResult(
                                        getName(),
                                        AgentResult.Status.SUCCESS,
                                        summary,
                                        details
                                );
                            });
                })
                .onErrorResume(error -> {
                    log.error("Feedback clustering failed: {}", error.getMessage());
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка при кластеризации: " + error.getMessage(),
                            Map.of("error", error.getMessage())
                    ));
                });
    }

    private List<Map<String, Object>> feedbackItems(Object value) {
        if (!(value instanceof List<?> items)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>(items.size());
        for (Object item : items) {
            if (!(item instanceof Map<?, ?> rawItem)) {
                throw new IllegalArgumentException("Each feedbackItems entry must be an object");
            }
            Map<String, Object> normalized = new LinkedHashMap<>();
            rawItem.forEach((key, nestedValue) -> {
                if (key != null) {
                    normalized.put(key.toString(), nestedValue);
                }
            });
            result.add(normalized);
        }
        return List.copyOf(result);
    }

    private Map<String, Object> feedbackMetricSignals(List<Map<String, Object>> feedbackItems) {
        Map<String, Object> signals = new LinkedHashMap<>();
        signals.put("feedback_item_count", feedbackItems.size());

        ScoreAggregate csat =
                scoreAggregate(feedbackItems, "rating", BigDecimal.ONE, BigDecimal.valueOf(5));
        putScoreAggregate(signals, "csat_score_sum", "csat_response_count", csat);

        ScoreAggregate predictedCsat =
                scoreAggregate(feedbackItems, "predictedCsat", BigDecimal.ONE, BigDecimal.valueOf(5));
        putScoreAggregate(signals, "predicted_csat_sum", "predicted_csat_count", predictedCsat);

        ScoreAggregate empathy =
                scoreAggregate(feedbackItems, "empathyScore", BigDecimal.ZERO, BigDecimal.ONE);
        putScoreAggregate(signals, "empathy_score_sum", "empathy_score_count", empathy);

        ScoreAggregate tone =
                scoreAggregate(feedbackItems, "toneScore", BigDecimal.ZERO, BigDecimal.ONE);
        putScoreAggregate(signals, "tone_review_score_sum", "tone_review_score_count", tone);

        putBooleanAggregate(
                signals,
                feedbackItems,
                "resolved",
                "resolved_feedback_count",
                "feedback_resolution_observation_count"
        );
        putBooleanAggregate(
                signals,
                feedbackItems,
                "thumbsDown",
                "negative_feedback_count",
                "feedback_event_count"
        );
        putBooleanAggregate(
                signals,
                feedbackItems,
                "escalated",
                "escalation_count",
                "conversation_routing_observation_count"
        );
        putBooleanAggregate(
                signals,
                feedbackItems,
                "escalationDecisionCorrect",
                "correct_escalation_decision_count",
                "escalation_decision_review_count"
        );
        putBooleanAggregate(
                signals,
                feedbackItems,
                "expertDisagreed",
                "expert_disagreement_count",
                "feedback_expert_review_count"
        );
        putCompleteReviewerAggregates(signals, feedbackItems);
        return signals;
    }

    private ScoreAggregate scoreAggregate(
            List<Map<String, Object>> feedbackItems,
            String key,
            BigDecimal minimum,
            BigDecimal maximum
    ) {
        BigDecimal sum = BigDecimal.ZERO;
        int count = 0;
        for (Map<String, Object> item : feedbackItems) {
            Optional<BigDecimal> value = decimalField(item, key, minimum, maximum);
            if (value.isPresent()) {
                sum = sum.add(value.get());
                count++;
            }
        }
        return new ScoreAggregate(sum, count);
    }

    private void putScoreAggregate(
            Map<String, Object> signals,
            String sumSignal,
            String countSignal,
            ScoreAggregate aggregate
    ) {
        if (aggregate.count() == 0) {
            return;
        }
        signals.put(sumSignal, aggregate.sum());
        signals.put(countSignal, aggregate.count());
    }

    private void putBooleanAggregate(
            Map<String, Object> signals,
            List<Map<String, Object>> feedbackItems,
            String field,
            String trueCountSignal,
            String observationCountSignal
    ) {
        int trueCount = 0;
        int observationCount = 0;
        for (Map<String, Object> item : feedbackItems) {
            Optional<Boolean> value = booleanField(item, field);
            if (value.isPresent()) {
                observationCount++;
                if (value.get()) {
                    trueCount++;
                }
            }
        }
        if (observationCount == 0) {
            return;
        }
        signals.put(trueCountSignal, trueCount);
        signals.put(observationCountSignal, observationCount);
    }

    private void putCompleteReviewerAggregates(
            Map<String, Object> signals,
            List<Map<String, Object>> feedbackItems
    ) {
        int overrides = 0;
        int accepted = 0;
        int reviewed = 0;
        for (Map<String, Object> item : feedbackItems) {
            Optional<Boolean> override = booleanField(item, "humanOverride");
            Optional<Boolean> reviewAccepted = booleanField(item, "reviewAccepted");
            if (override.isPresent() != reviewAccepted.isPresent()) {
                throw new IllegalArgumentException(
                        "humanOverride and reviewAccepted must be provided together for a reviewed output"
                );
            }
            if (override.isEmpty()) {
                continue;
            }
            reviewed++;
            if (override.get()) {
                overrides++;
            }
            if (reviewAccepted.get()) {
                accepted++;
            }
        }
        if (reviewed == 0) {
            return;
        }
        signals.put("human_override_count", overrides);
        signals.put("accepted_review_count", accepted);
        signals.put("complete_reviewer_output_count", reviewed);
    }

    private Optional<BigDecimal> decimalField(
            Map<String, Object> item,
            String key,
            BigDecimal minimum,
            BigDecimal maximum
    ) {
        if (!item.containsKey(key) || item.get(key) == null) {
            return Optional.empty();
        }
        BigDecimal value;
        try {
            Object raw = item.get(key);
            value = raw instanceof BigDecimal decimal
                    ? decimal
                    : new BigDecimal(raw.toString().trim());
        } catch (RuntimeException error) {
            throw new IllegalArgumentException(key + " must be numeric", error);
        }
        if (value.compareTo(minimum) < 0 || value.compareTo(maximum) > 0) {
            throw new IllegalArgumentException(
                    key + " must be between " + minimum + " and " + maximum
            );
        }
        return Optional.of(value);
    }

    private Optional<Boolean> booleanField(Map<String, Object> item, String key) {
        if (!item.containsKey(key) || item.get(key) == null) {
            return Optional.empty();
        }
        Object raw = item.get(key);
        if (raw instanceof Boolean bool) {
            return Optional.of(bool);
        }
        String value = raw.toString().trim();
        if ("true".equalsIgnoreCase(value)) {
            return Optional.of(true);
        }
        if ("false".equalsIgnoreCase(value)) {
            return Optional.of(false);
        }
        throw new IllegalArgumentException(key + " must be boolean");
    }

    private int defaultMinClusterSize(List<Map<String, Object>> feedbackItems) {
        return feedbackItems.size() <= 10 ? 1 : 3;
    }

    private int integerValue(Object value, int defaultValue) {
        if (value instanceof Number number) {
            return Math.max(1, number.intValue());
        }
        if (value instanceof String text) {
            try {
                return Math.max(1, Integer.parseInt(text.trim()));
            } catch (NumberFormatException ignored) {
                return defaultValue;
            }
        }
        return defaultValue;
    }

    private record ScoreAggregate(BigDecimal sum, int count) {
    }
}
