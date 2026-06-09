package com.svedentsov.qa.knowledge.decomposition.service;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class KnowledgeStructureParserTest {

    private final KnowledgeStructureParser parser = new KnowledgeStructureParser();

    @Test
    void parsesHeadingBasedAnalyticsIntoTypedFragments() {
        String content = """
                # Checkout rollback analytics

                ## User workflow

                Scenario: user pays for order and receives confirmation.
                Expected result: order is paid and visible in history.

                ## API contract

                POST /api/orders responds with JSON payload and status 201.

                ## Kafka event

                Topic order.has_rolled_back is produced when payment rollback is completed.

                ## Open question

                TBD: clarify retry policy for failed rollback notifications.
                """;

        var fragments = parser.parse("Checkout rollback analytics", content, Map.of(
                "structure", Map.of("maxSectionChars", 9000)
        ));

        assertThat(fragments).hasSize(4);
        assertThat(fragments)
                .extracting(KnowledgeStructureParser.ParsedFragment::fragmentType)
                .containsExactly("WORKFLOW", "API_CONTRACT", "INTEGRATION_EVENT", "OPEN_QUESTION");
        assertThat(fragments.get(0).testModelSource()).isTrue();
        assertThat(fragments.get(3).testModelSource()).isFalse();
        assertThat(fragments.get(2).riskScore()).isGreaterThanOrEqualTo(0.6);
    }

    @Test
    void chunksLargeSectionsUsingProfileLimit() {
        String content = "## Long rule\n\n" + "Business rule expected result. ".repeat(180);

        var fragments = parser.parse("Large analytics", content, Map.of(
                "structure", Map.of("maxSectionChars", 1500)
        ));

        assertThat(fragments).hasSizeGreaterThan(1);
        assertThat(fragments)
                .allSatisfy(fragment -> assertThat(fragment.content().length()).isLessThanOrEqualTo(1500));
    }
}
