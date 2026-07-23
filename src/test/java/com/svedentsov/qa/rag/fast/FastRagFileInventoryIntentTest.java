package com.svedentsov.qa.rag.fast;

import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FastRagFileInventoryIntentTest {

    private final FastRagEligibilityPolicy policy = new FastRagEligibilityPolicy(true, 240, 2048, 4);

    @Test
    void recognizesProductionRussianFollowUpWithInheritedSource() {
        RagQueryRequest request = request("какие файлы еще есть в системе?", List.of(UUID.randomUUID()));

        assertThat(policy.decide(request))
                .extracting(
                        FastRagEligibilityPolicy.Decision::eligible,
                        FastRagEligibilityPolicy.Decision::route,
                        FastRagEligibilityPolicy.Decision::reason
                )
                .containsExactly(
                        true,
                        FastRagEligibilityPolicy.Route.EXPLICIT_SOURCE,
                        FastRagEligibilityPolicy.Reason.ELIGIBLE_FILE_INVENTORY
                );
    }

    @Test
    void recognizesFileInventoryWithoutExplicitSource() {
        RagQueryRequest request = request("List the other files available in the system", List.of());

        assertThat(policy.decide(request))
                .extracting(
                        FastRagEligibilityPolicy.Decision::eligible,
                        FastRagEligibilityPolicy.Decision::route,
                        FastRagEligibilityPolicy.Decision::reason
                )
                .containsExactly(
                        true,
                        FastRagEligibilityPolicy.Route.INDEXED_LOOKUP,
                        FastRagEligibilityPolicy.Reason.ELIGIBLE_FILE_INVENTORY
                );
    }

    @Test
    void doesNotMisclassifyAQuestionAboutFileContents() {
        assertThat(FastRagFileInventoryIntent.matches("что содержится в файле source_text_1.txt?"))
                .isFalse();
    }

    @Test
    void recognizesTruncationMarkerAsARepeatableInventoryRequest() {
        assertThat(FastRagFileInventoryIntent.matches("Показаны первые 100 файлов"))
                .isTrue();
        assertThat(FastRagFileInventoryIntent.requestedLimit("Показаны первые 100 файлов"))
                .hasValue(100);
    }

    @Test
    void extractsDeterministicLimitFromInventoryFollowUp() {
        assertThat(FastRagFileInventoryIntent.requestedLimit("оставь только 10"))
                .hasValue(10);
        assertThat(FastRagFileInventoryIntent.requestedLimit("keep only the first 7"))
                .hasValue(7);
    }

    private RagQueryRequest request(String query, List<UUID> pageIds) {
        return new RagQueryRequest(
                query,
                UUID.randomUUID(),
                null,
                4,
                null,
                List.of(),
                pageIds,
                null,
                null
        );
    }
}
