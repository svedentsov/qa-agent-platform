package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.FailureDiagnosticsResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FailureDiagnosticsDiffServiceTest {

    private final FailureDiagnosticsDiffService service = new FailureDiagnosticsDiffService();

    @Test
    void shouldReturnEqualChunkForMatchingText() {
        FailureDiagnosticsResponse.DiffDto diff = service.buildDiff(
                "Refund is available within 14 days.",
                "Refund is available within 14 days."
        );

        assertEquals("sentence_lcs", diff.mode());
        assertEquals("Refund is available within 14 days.", diff.expectedText());
        assertEquals("Refund is available within 14 days.", diff.actualText());
        assertEquals(List.of("equal"), diff.chunks().stream().map(FailureDiagnosticsResponse.DiffChunkDto::type).toList());
    }

    @Test
    void shouldHighlightMissingExpectedPolicyClauseAsAdded() {
        FailureDiagnosticsResponse.DiffDto diff = service.buildDiff(
                "Refund is available within 14 days. Partial usage is eligible for prorated refund.",
                "Refund is available within 14 days."
        );

        assertTrue(diff.chunks().stream().anyMatch(chunk ->
                "added".equals(chunk.type())
                        && chunk.text().contains("Partial usage is eligible")
                        && chunk.oldLines() == 1
                        && chunk.newLines() == 0
        ));
    }

    @Test
    void shouldHighlightIncorrectActualStatementAsRemoved() {
        FailureDiagnosticsResponse.DiffDto diff = service.buildDiff(
                "Refund is available within 14 days.",
                "Refund is only available within 7 days."
        );

        assertTrue(diff.chunks().stream().anyMatch(chunk ->
                "removed".equals(chunk.type()) && chunk.text().contains("7 days")
        ));
        assertTrue(diff.chunks().stream().anyMatch(chunk ->
                "added".equals(chunk.type()) && chunk.text().contains("14 days")
        ));
    }

    @Test
    void shouldHandleBlankExpectedAndActual() {
        FailureDiagnosticsResponse.DiffDto diff = service.buildDiff("  ", null);

        assertTrue(diff.chunks().isEmpty());
        assertEquals("", diff.expectedText());
        assertEquals("", diff.actualText());
    }
}
