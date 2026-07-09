package com.svedentsov.qa.agent.feedback.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.feedback.tools.FeedbackClusterer;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class UserFeedbackClustererAgentTest {

    private final UserFeedbackClustererAgent agent = new UserFeedbackClustererAgent(new FeedbackClusterer());

    @Test
    void keepsSingleImportantThemeForSmallChatPayloads() {
        List<Map<String, Object>> feedback = List.of(
                Map.of("text", "Payment card authorization failed with confusing 3DS error", "rating", 2, "category", "payments"),
                Map.of("text", "Refund status is hard to find after card payment", "rating", 3, "category", "refunds"),
                Map.of("text", "Payment timeout message does not explain whether money was captured", "rating", 1, "category", "payments"),
                Map.of("text", "3DS challenge retry button is missing on mobile checkout", "rating", 2, "category", "payments")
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
}
