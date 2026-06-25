package com.svedentsov.qa.rag.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RagResponseProcessorTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final RagResponseProcessor processor = new RagResponseProcessor(
            new JsonExtractorUtil(objectMapper),
            objectMapper
    );

    @Test
    void extractsFinalAnswerFromPrefacedPlainMarkdownFence() {
        String raw = """
                Here is a JSON answer:

                ```
                {"extractedFacts":[],"finalAnswer":"Retry window is 15 minutes."}
                ```
                """;

        assertThat(processor.extractFinalAnswer(raw))
                .isEqualTo("Retry window is 15 minutes.");
    }

    @Test
    void extractsFinalAnswerFromMalformedJsonWithMissingClosingQuote() {
        String raw = """
                ```json
                {
                  "extractedFacts": [],
                  "finalAnswer": "Tax rate: 7.25%.
                }
                ```
                """;

        assertThat(processor.extractFinalAnswer(raw))
                .isEqualTo("Tax rate: 7.25%.");
    }

    @Test
    void stabilizesExactValuesFromSourceCitations() {
        SourceCitation citation = new SourceCitation(
                "RAG UI Exact",
                "Tax rate: 7.25%. Availability target: 99.95%. Exact safety token: SAFE-RAG-441.",
                Map.of(),
                "kb-exact",
                null
        );

        String stabilized = processor.stabilizeFinalAnswerFromSources(
                "Tax rate: 7,25%. Availability target: 99,95%.",
                List.of(citation),
                "report exact safety token and preserve exact numbers"
        );

        assertThat(stabilized)
                .contains("7.25%")
                .contains("99.95%")
                .contains("SAFE-RAG-441 [[kb-exact]]")
                .doesNotContain("7,25%")
                .doesNotContain("99,95%");
    }

    @Test
    void stabilizesLocalizedMeasuredUnitsFromSourceCitations() {
        SourceCitation citation = new SourceCitation(
                "RAG UI Numeric",
                "Retention limit: 180 days. Retry window: 15 minutes. Gold plan SLA: 1 hour.",
                Map.of(),
                "kb-numeric",
                null
        );

        String stabilized = processor.stabilizeFinalAnswerFromSources(
                "Retention limit: 180 \u0434\u043d\u0435\u0439. Retry window: 15 \u043c\u0438\u043d\u0443\u0442. Gold plan SLA: 1 \u0447\u0430\u0441.",
                List.of(citation),
                "preserve exact units"
        );

        assertThat(stabilized)
                .contains("180 days")
                .contains("15 minutes")
                .contains("1 hour")
                .doesNotContain("180 \u0434\u043d\u0435\u0439")
                .doesNotContain("15 \u043c\u0438\u043d\u0443\u0442")
                .doesNotContain("1 \u0447\u0430\u0441");
    }

    @Test
    void stabilizesRequestRateAndRequestedOwnerFromSourceCitations() {
        SourceCitation citation = new SourceCitation(
                "RAG UI Beta",
                "API rate limit: 120 requests per minute. Rollback code: Blue-17. Release gate owner: Mira Ops.",
                Map.of(),
                "kb-beta",
                null
        );

        String stabilized = processor.stabilizeFinalAnswerFromSources(
                "API rate limit: 120 \u0437\u0430\u043f\u0440\u043e\u0441\u043e\u0432 \u0432 \u043c\u0438\u043d\u0443\u0442\u0443.",
                List.of(citation),
                "rate limit rollback code and owner"
        );

        assertThat(stabilized)
                .contains("120 requests per minute")
                .contains("Blue-17 [[kb-beta]]")
                .contains("Mira Ops [[kb-beta]]")
                .doesNotContain("120 \u0437\u0430\u043f\u0440\u043e\u0441\u043e\u0432 \u0432 \u043c\u0438\u043d\u0443\u0442\u0443");
    }

    @Test
    void appendsRequestedRetryWindowAndPlanSlaFields() {
        SourceCitation conflict = new SourceCitation(
                "RAG UI Conflict A",
                "The production retry window is 15 minutes. The owner is Team Aster.",
                Map.of(),
                "kb-conflict",
                null
        );
        SourceCitation table = new SourceCitation(
                "RAG UI Table",
                "Facts table in prose: plan Gold has SLA 1 hour and owner Support C.",
                Map.of(),
                "kb-table",
                null
        );

        String stabilized = processor.stabilizeFinalAnswerFromSources(
                "Owner is Team Aster. Owner is Support C.",
                List.of(conflict, table),
                "retry window plan SLA owner"
        );

        assertThat(stabilized)
                .contains("15 minutes [[kb-conflict]]")
                .contains("Plan Gold SLA: 1 hour, owner Support C [[kb-table]]");
    }

    @Test
    void appendsRequestedCacheTestCode() {
        SourceCitation citation = new SourceCitation(
                "RAG UI Cache A",
                "Cache test code: cache-red-11. Cache test owner: Iris Alpha. Cache test number: 31.",
                Map.of(),
                "kb-cache-a",
                null
        );

        String stabilized = processor.stabilizeFinalAnswerFromSources(
                "Owner: Iris Alpha. Number: 31.",
                List.of(citation),
                "code owner number"
        );

        assertThat(stabilized)
                .contains("cache-red-11 [[kb-cache-a]]");
    }
}
