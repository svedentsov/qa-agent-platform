package com.svedentsov.qa.agent.feedback.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.feedback.tools.FeedbackClusterer;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class UserFeedbackClustererAgentTest {

    private final UserFeedbackClustererAgent agent =
            new UserFeedbackClustererAgent(new FeedbackClusterer());

    @Test
    void keepsSingleImportantThemeForSmallChatPayloads() {
        List<Map<String, Object>> feedback = List.of(
                Map.of(
                        "text",
                        "Payment card authorization failed with confusing 3DS error",
                        "rating",
                        2,
                        "category",
                        "payments"
                ),
                Map.of(
                        "text",
                        "Refund status is hard to find after card payment",
                        "rating",
                        3,
                        "category",
                        "refunds"
                ),
                Map.of(
                        "text",
                        "Payment timeout message does not explain whether money was captured",
                        "rating",
                        1,
                        "category",
                        "payments"
                ),
                Map.of(
                        "text",
                        "3DS challenge retry button is missing on mobile checkout",
                        "rating",
                        2,
                        "category",
                        "payments"
                )
        );

        StepVerifier.create(agent.execute(new AgentContext(Map.of("feedbackItems", feedback))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    @SuppressWarnings("unchecked")
                    List<String> topThemes = (List<String>) result.details().get("topThemes");
                    assertThat(topThemes).anyMatch(theme -> theme.startsWith("Payments"));
                    assertThat(topThemes).anyMatch(theme -> theme.startsWith("Refunds"));
                })
                .verifyComplete();
    }

    @Test
    void emitsExactFeedbackSignalsOnlyFromExplicitFields() {
        List<Map<String, Object>> feedback = List.of(
                feedback(
                        "Payment failed",
                        2,
                        3,
                        "0.8",
                        "0.9",
                        true,
                        true,
                        true,
                        true,
                        false,
                        true,
                        false
                ),
                feedback(
                        "Refund was resolved",
                        4,
                        4,
                        "0.6",
                        "0.7",
                        false,
                        true,
                        false,
                        true,
                        true,
                        false,
                        true
                ),
                feedback(
                        "Escalation was wrong",
                        5,
                        null,
                        null,
                        null,
                        true,
                        false,
                        false,
                        false,
                        false,
                        false,
                        true
                ),
                feedback(
                        "Checkout feedback",
                        3,
                        null,
                        null,
                        null,
                        false,
                        true,
                        true,
                        null,
                        null,
                        true,
                        false
                )
        );

        StepVerifier.create(agent.execute(new AgentContext(Map.of("feedbackItems", feedback))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    assertThat(result.details())
                            .containsEntry("feedback_item_count", 4)
                            .containsEntry("csat_score_sum", new BigDecimal("14"))
                            .containsEntry("csat_response_count", 4)
                            .containsEntry("predicted_csat_sum", new BigDecimal("7"))
                            .containsEntry("predicted_csat_count", 2)
                            .containsEntry("empathy_score_sum", new BigDecimal("1.4"))
                            .containsEntry("empathy_score_count", 2)
                            .containsEntry("tone_review_score_sum", new BigDecimal("1.6"))
                            .containsEntry("tone_review_score_count", 2)
                            .containsEntry("escalation_count", 2)
                            .containsEntry("conversation_routing_observation_count", 4)
                            .containsEntry("correct_escalation_decision_count", 2)
                            .containsEntry("escalation_decision_review_count", 3)
                            .containsEntry("expert_disagreement_count", 1)
                            .containsEntry("feedback_expert_review_count", 3)
                            .containsEntry("resolved_feedback_count", 3)
                            .containsEntry("feedback_resolution_observation_count", 4)
                            .containsEntry("negative_feedback_count", 2)
                            .containsEntry("feedback_event_count", 4)
                            .containsEntry("human_override_count", 2)
                            .containsEntry("accepted_review_count", 2)
                            .containsEntry("complete_reviewer_output_count", 4);
                })
                .verifyComplete();
    }

    @Test
    void leavesUnobservedOptionalMetricsOutInsteadOfInventingZeros() {
        List<Map<String, Object>> feedback = List.of(
                Map.of("text", "Payment failed", "rating", 2),
                Map.of("text", "Refund is slow", "rating", 4)
        );

        StepVerifier.create(agent.execute(new AgentContext(Map.of("feedbackItems", feedback))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    assertThat(result.details())
                            .containsEntry("feedback_item_count", 2)
                            .containsEntry("csat_score_sum", new BigDecimal("6"))
                            .containsEntry("csat_response_count", 2)
                            .doesNotContainKeys(
                                    "predicted_csat_sum",
                                    "empathy_score_sum",
                                    "escalation_count",
                                    "resolved_feedback_count",
                                    "human_override_count",
                                    "tone_review_score_sum"
                            );
                })
                .verifyComplete();
    }

    @Test
    void rejectsEmptyFeedbackInsteadOfReturningDemoMetrics() {
        AgentContext context = new AgentContext(Map.of("feedbackItems", List.of()));

        assertThat(agent.canHandle(context)).isFalse();
        StepVerifier.create(agent.execute(context))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.FAILURE);
                    assertThat(result.summary()).contains("feedbackItems must contain at least one");
                })
                .verifyComplete();
    }

    private Map<String, Object> feedback(
            String text,
            Integer rating,
            Integer predictedCsat,
            String empathyScore,
            String toneScore,
            Boolean escalated,
            Boolean resolved,
            Boolean thumbsDown,
            Boolean escalationDecisionCorrect,
            Boolean expertDisagreed,
            Boolean humanOverride,
            Boolean reviewAccepted
    ) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("text", text);
        item.put("rating", rating);
        put(item, "predictedCsat", predictedCsat);
        put(item, "empathyScore", empathyScore);
        put(item, "toneScore", toneScore);
        put(item, "escalated", escalated);
        put(item, "resolved", resolved);
        put(item, "thumbsDown", thumbsDown);
        put(item, "escalationDecisionCorrect", escalationDecisionCorrect);
        put(item, "expertDisagreed", expertDisagreed);
        put(item, "humanOverride", humanOverride);
        put(item, "reviewAccepted", reviewAccepted);
        return item;
    }

    private void put(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }
}
