package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportRepository;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRunContext;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSnapshot;
import com.svedentsov.qa.pushquality.domain.PushReportFingerprint;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushExportStructuredWriterTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "7a000000-0000-4000-8000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "7a000000-0000-4000-8000-000000000002"
    );
    private static final String REPORT = "f".repeat(64);

    @Test
    void writesFullRemediationContractWithoutPrivateContent()
            throws Exception {
        ObjectMapper json = new ObjectMapper();
        ExportRepository repository = repository();
        PushExportStructuredWriter writer =
                new PushExportStructuredWriter(repository, json);
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        writer.writeStructuredJson(snapshot(), REPORT, output).block();

        assertThat(sha256(output.toByteArray()))
                .isEqualTo(
                        "c62abd5204e16078866f2d98a00aed72"
                                + "108ca51a649d56926c97c88e664c0959"
                );

        JsonNode document = json.readTree(output.toByteArray());
        assertThat(document.path("schemaVersion").asText())
                .isEqualTo("push-structured-remediation-json-v1");
        assertThat(document.path("reportFingerprint").asText())
                .isEqualTo(REPORT);
        assertThat(document.path("rowCount").asInt()).isOne();
        JsonNode row = document.path("rows").get(0);
        assertThat(row.path("remediations").get(0)
                .path("actionCode").asText())
                .isEqualTo("FIX_LANGUAGE_OR_GRAMMAR");
        assertThat(row.path("generatedRewriteAvailable").asBoolean())
                .isFalse();
        assertThat(document.toString())
                .doesNotContain("private title", "recipient-raw");
    }

    @Test
    void writesStableHumanReadableSummary() throws Exception {
        PushExportStructuredWriter writer =
                new PushExportStructuredWriter(
                        repository(),
                        new ObjectMapper()
                );
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        writer.writeHumanSummary(snapshot(), REPORT, output).block();

        assertThat(sha256(output.toByteArray()))
                .isEqualTo(
                        "4498081de37dc2bf929fcfbaa3a0d60"
                                + "e873c78a7b59264e2a44d37f2a8940e84"
                );

        String text = output.toString(StandardCharsets.UTF_8);
        assertThat(text)
                .contains(
                        "Отчёт по качеству push-контента",
                        "schemaVersion: push-human-summary-v1",
                        "reportFingerprint: " + REPORT,
                        "rows: 1",
                        "requiresHumanReview: 1",
                        "- REVIEW: 1",
                        "- FIX_LANGUAGE_OR_GRAMMAR: 1",
                        "generatedRewriteAvailable: false"
                )
                .doesNotContain("private title", "recipient-raw");
    }

    @Test
    void writesSafeReproducibleEvaluatorResults()
            throws Exception {
        ObjectMapper json = new ObjectMapper();
        PushExportStructuredWriter writer = new PushExportStructuredWriter(
                repository(rowWithEvaluatorResults()),
                json
        );
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        writer.writeStructuredJson(snapshot(), REPORT, output).block();

        JsonNode results = json.readTree(output.toByteArray())
                .path("rows").get(0).path("evaluatorResults");
        assertThat(results).hasSize(1);
        JsonNode result = results.get(0);
        assertThat(result.path("evaluatorCode").asText())
                .isEqualTo("TOV_FRIENDLY_TONE");
        assertThat(result.path("status").asText())
                .isEqualTo("COMPLETED");
        assertThat(result.path("score").decimalValue())
                .isEqualByComparingTo("88.889");
        assertThat(result.toString())
                .doesNotContain(
                        "rawPrompt",
                        "recipient",
                        "reasoning"
                );
    }

    @Test
    void rejectsMalformedOrInvalidEvaluatorExportContent() {
        assertThatThrownBy(() -> withEvaluatorResults(row(), "{}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("bounded array");
        assertThatThrownBy(() -> withEvaluatorResults(row(), "{not-json"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("are invalid");
        assertThatThrownBy(() -> withEvaluatorResults(
                row(),
                "[{\"status\":{\"rawPrompt\":\"private\"}}]"
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("status");
    }

    private static ExportRepository repository() {
        return repository(row());
    }

    private static ExportRepository repository(ExportRow exportRow) {
        ExportRepository repository = mock(ExportRepository.class);
        ExportSnapshot snapshot = snapshot();
        when(repository.loadRowPage(
                PROJECT_ID,
                RUN_ID,
                0,
                PushExportReportService.ROW_PAGE_SIZE
        )).thenReturn(Mono.just(List.of(exportRow)));
        when(repository.loadRowPage(
                PROJECT_ID,
                RUN_ID,
                1,
                PushExportReportService.ROW_PAGE_SIZE
        )).thenReturn(Mono.just(List.of()));
        when(repository.findCompletedRun(RUN_ID))
                .thenReturn(Mono.just(snapshot.context()));
        return repository;
    }

    private static ExportSnapshot snapshot() {
        ExportRunContext context = new ExportRunContext(
                PROJECT_ID,
                RUN_ID,
                "a".repeat(64),
                "AVAILABLE",
                new ColumnMapping(
                        "user_id",
                        "title",
                        "description"
                ),
                3,
                1,
                2,
                "b".repeat(64)
        );
        return new ExportSnapshot(
                context,
                List.of(),
                PushReportFingerprint.selectionFingerprint(
                        PROJECT_ID,
                        RUN_ID,
                        List.of()
                )
        );
    }

    private static ExportRow row() {
        return new ExportRow(
                UUID.fromString(
                        "7a000000-0000-4000-8000-000000000003"
                ),
                UUID.fromString(
                        "7a000000-0000-4000-8000-000000000004"
                ),
                UUID.fromString(
                        "7a000000-0000-4000-8000-000000000005"
                ),
                1,
                "c".repeat(64),
                "d".repeat(64),
                "REVIEW",
                "REVIEW",
                BigDecimal.valueOf(72),
                "MEDIUM",
                List.of("LANGUAGE_QUALITY"),
                "[{\"field\":\"title\",\"excerpt\":\"ошбка\"}]",
                List.of("FIX_LANGUAGE_OR_GRAMMAR"),
                "Исправьте локальную языковую ошибку.",
                """
                        [{
                          "findingId":"7a000000-0000-4000-8000-000000000006",
                          "ruleCode":"LANGUAGE_QUALITY",
                          "status":"AVAILABLE",
                          "actionCode":"FIX_LANGUAGE_OR_GRAMMAR",
                          "targetFields":["title"],
                          "guidance":"Исправьте локальную языковую ошибку.",
                          "constraints":["DO_NOT_AUTO_APPLY"],
                          "requiresExternalFact":false,
                          "source":"RULE_TEMPLATE",
                          "validationStatus":"VALIDATED",
                          "definitionVersion":"push-remediation-v1"
                        }]
                        """,
                List.of(),
                null,
                true,
                2,
                "rules-v2",
                "capability-v1",
                "e".repeat(64),
                "push-remediation-v1"
        );
    }

    private static ExportRow rowWithEvaluatorResults() {
        return withEvaluatorResults(
                row(),
                """
                        [{
                          "evaluatorCode":"TOV_FRIENDLY_TONE",
                          "evaluatorVersionId":"7a000000-0000-4000-8000-000000000007",
                          "evaluatorVersion":2,
                          "familyCode":"TOV",
                          "status":"COMPLETED",
                          "score":88.889,
                          "safeSummaryCode":"PASS",
                          "applicable":true,
                          "rawPrompt":"do not export me",
                          "recipient":"recipient-raw",
                          "reasoning":"private reasoning"
                        }]
                        """
        );
    }

    private static ExportRow withEvaluatorResults(
            ExportRow source,
            String evaluatorResults
    ) {
        return new ExportRow(
                source.rowId(),
                source.originRowId(),
                source.rowEvaluationId(),
                source.rowNumber(),
                source.userIdHmac(),
                source.contentHash(),
                source.systemVerdict(),
                source.effectiveVerdict(),
                source.qualityScore(),
                source.maximumSeverity(),
                source.issueCodes(),
                source.evidenceJson(),
                source.recommendationCodes(),
                source.recommendationSummary(),
                source.remediationsJson(),
                source.claimTypes(),
                source.clusterId(),
                source.requiresHumanReview(),
                source.profileVersion(),
                source.ruleVersion(),
                source.modelCapabilityProfileVersion(),
                source.modelFingerprint(),
                source.recommendationPolicyVersion(),
                evaluatorResults
        );
    }

    private static String sha256(byte[] value) throws Exception {
        return java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256")
                        .digest(value)
        );
    }
}
