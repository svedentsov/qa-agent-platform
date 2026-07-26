package com.svedentsov.qa.agent.feedback.tools;

import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FeedbackClustererTest {

    private final FeedbackClusterer clusterer = new FeedbackClusterer();

    @Test
    void clustersAgentChatTextPayloadsByPaymentAndRefundThemes() {
        List<Map<String, Object>> feedback = List.of(
                Map.of("text", "Payment card authorization failed with confusing 3DS error", "rating", 2, "category", "payments"),
                Map.of("text", "Refund status is hard to find after card payment", "rating", 3, "category", "refunds"),
                Map.of("text", "Payment timeout message does not explain whether money was captured", "rating", 1, "category", "payments"),
                Map.of("text", "3DS challenge retry button is missing on mobile checkout", "rating", 2, "category", "payments")
        );

        StepVerifier.create(clusterer.cluster(feedback, 3, 1))
                .assertNext(report -> {
                    assertThat(report.getTopThemes()).anyMatch(theme -> theme.startsWith("Payments"));
                    assertThat(report.getTopThemes()).anyMatch(theme -> theme.startsWith("Refunds"));
                    assertThat(report.getClusters())
                            .flatExtracting(cluster -> cluster.getSampleFeedback())
                            .contains("Payment card authorization failed with confusing 3DS error");
                })
                .verifyComplete();
    }

    @Test
    void emptyInputProducesAnEmptyReportInsteadOfDemoData() {
        StepVerifier.create(clusterer.cluster(List.of(), 3, 1))
                .assertNext(report -> {
                    assertThat(report.getTotalItems()).isZero();
                    assertThat(report.getClusters()).isEmpty();
                    assertThat(report.getTopThemes()).isEmpty();
                    assertThat(report.getOutliers()).isEmpty();
                })
                .verifyComplete();
    }
}
