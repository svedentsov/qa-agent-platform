package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.CorrectedSelection;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRunContext;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSelection;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportType.CORRECTED_CSV;
import static com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportType.STRUCTURED_JSON;
import static org.assertj.core.api.Assertions.assertThat;

class PushReportFingerprintTest {

    private static final UUID PROJECT_ID =
            UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID RUN_ID =
            UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final UUID FIRST_ROW_ID =
            UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final UUID SECOND_ROW_ID =
            UUID.fromString("30000000-0000-0000-0000-000000000002");
    private static final UUID FIRST_INITIAL_EVALUATION_ID =
            UUID.fromString("40000000-0000-0000-0000-000000000001");
    private static final UUID SECOND_INITIAL_EVALUATION_ID =
            UUID.fromString("40000000-0000-0000-0000-000000000002");
    private static final UUID FIRST_CORRECTED_EVALUATION_ID =
            UUID.fromString("50000000-0000-0000-0000-000000000001");
    private static final UUID SECOND_CORRECTED_EVALUATION_ID =
            UUID.fromString("50000000-0000-0000-0000-000000000002");

    @Test
    void selectionFingerprintIsDeterministicAcrossInputOrder() {
        ExportSelection first = new ExportSelection(
                FIRST_ROW_ID,
                FIRST_CORRECTED_EVALUATION_ID
        );
        ExportSelection second = new ExportSelection(
                SECOND_ROW_ID,
                SECOND_CORRECTED_EVALUATION_ID
        );

        String ordered = PushReportFingerprint.selectionFingerprint(
                PROJECT_ID,
                RUN_ID,
                List.of(first, second)
        );
        String reversed = PushReportFingerprint.selectionFingerprint(
                PROJECT_ID,
                RUN_ID,
                List.of(second, first)
        );

        assertThat(ordered)
                .matches("[0-9a-f]{64}")
                .isEqualTo(reversed);
    }

    @Test
    void selectionFingerprintChangesForAnExplicitSelectionValue() {
        ExportSelection selected = new ExportSelection(
                FIRST_ROW_ID,
                FIRST_CORRECTED_EVALUATION_ID
        );
        ExportSelection anotherRevision = new ExportSelection(
                FIRST_ROW_ID,
                UUID.fromString("50000000-0000-0000-0000-000000000099")
        );

        assertThat(PushReportFingerprint.selectionFingerprint(
                PROJECT_ID,
                RUN_ID,
                List.of(selected)
        )).isNotEqualTo(PushReportFingerprint.selectionFingerprint(
                PROJECT_ID,
                RUN_ID,
                List.of(anotherRevision)
        ));
    }

    @Test
    void reportFingerprintCanonicalizesRowsAndCorrectedSelections() {
        ExportRow firstRow = exportRow(
                FIRST_ROW_ID,
                FIRST_INITIAL_EVALUATION_ID,
                1,
                "a".repeat(64),
                "WARN",
                new BigDecimal("74.50")
        );
        ExportRow secondRow = exportRow(
                SECOND_ROW_ID,
                SECOND_INITIAL_EVALUATION_ID,
                2,
                "b".repeat(64),
                "PASS",
                new BigDecimal("91.00")
        );
        CorrectedSelection firstCorrection = correctedSelection(
                FIRST_ROW_ID,
                FIRST_CORRECTED_EVALUATION_ID,
                1,
                "c".repeat(64),
                "PASS",
                new BigDecimal("88.0")
        );
        CorrectedSelection secondCorrection = correctedSelection(
                SECOND_ROW_ID,
                SECOND_CORRECTED_EVALUATION_ID,
                2,
                "d".repeat(64),
                "WARN",
                new BigDecimal("79.0")
        );
        String orderedSelections = selectionFingerprint(
                List.of(firstCorrection, secondCorrection)
        );
        String reversedSelections = selectionFingerprint(
                List.of(secondCorrection, firstCorrection)
        );

        String ordered = PushReportFingerprint.reportFingerprint(
                CORRECTED_CSV,
                context(1, 2),
                List.of(firstRow, secondRow),
                List.of(firstCorrection, secondCorrection),
                orderedSelections
        );
        String reversed = PushReportFingerprint.reportFingerprint(
                CORRECTED_CSV,
                context(1, 2),
                List.of(secondRow, firstRow),
                List.of(secondCorrection, firstCorrection),
                reversedSelections
        );

        assertThat(ordered)
                .matches("[0-9a-f]{64}")
                .isEqualTo(reversed)
                .isEqualTo(
                        "8280ae067550097e32b8e0f41f2590bc"
                                + "b4d112449241e4d64aa97e19d8d06141"
                );
    }

    @Test
    void reportFingerprintChangesWhenLogicalEvaluationOrSnapshotChanges() {
        ExportRow baseline = exportRow(
                FIRST_ROW_ID,
                FIRST_INITIAL_EVALUATION_ID,
                1,
                "a".repeat(64),
                "WARN",
                new BigDecimal("74.50")
        );
        ExportRow changedScore = exportRow(
                FIRST_ROW_ID,
                FIRST_INITIAL_EVALUATION_ID,
                1,
                "a".repeat(64),
                "WARN",
                new BigDecimal("75.50")
        );
        String emptySelection = PushReportFingerprint.selectionFingerprint(
                PROJECT_ID,
                RUN_ID,
                List.of()
        );
        String fingerprint = PushReportFingerprint.reportFingerprint(
                CORRECTED_CSV,
                context(1, 1),
                List.of(baseline),
                List.of(),
                emptySelection
        );

        assertThat(PushReportFingerprint.reportFingerprint(
                CORRECTED_CSV,
                context(1, 1),
                List.of(changedScore),
                List.of(),
                emptySelection
        )).isNotEqualTo(fingerprint);
        assertThat(PushReportFingerprint.reportFingerprint(
                CORRECTED_CSV,
                context(2, 1),
                List.of(baseline),
                List.of(),
                emptySelection
        )).isNotEqualTo(fingerprint);
    }

    @Test
    void reportFingerprintNormalizesDecimalTransportRepresentation() {
        ExportRow twoDecimalPlaces = exportRow(
                FIRST_ROW_ID,
                FIRST_INITIAL_EVALUATION_ID,
                1,
                "a".repeat(64),
                "WARN",
                new BigDecimal("74.50")
        );
        ExportRow fourDecimalPlaces = exportRow(
                FIRST_ROW_ID,
                FIRST_INITIAL_EVALUATION_ID,
                1,
                "a".repeat(64),
                "WARN",
                new BigDecimal("74.5000")
        );
        String emptySelection = PushReportFingerprint.selectionFingerprint(
                PROJECT_ID,
                RUN_ID,
                List.of()
        );

        assertThat(PushReportFingerprint.reportFingerprint(
                CORRECTED_CSV,
                context(1, 1),
                List.of(twoDecimalPlaces),
                List.of(),
                emptySelection
        )).isEqualTo(PushReportFingerprint.reportFingerprint(
                CORRECTED_CSV,
                context(1, 1),
                List.of(fourDecimalPlaces),
                List.of(),
                emptySelection
        ));
    }

    @Test
    void evaluatorResultsParticipateOnlyWhenPresent() {
        ExportRow baseline = exportRow(
                FIRST_ROW_ID,
                FIRST_INITIAL_EVALUATION_ID,
                1,
                "a".repeat(64),
                "WARN",
                new BigDecimal("74.500")
        );
        ExportRow withEvaluatorResults = withEvaluatorResults(
                baseline,
                "[{\"evaluatorCode\":\"CONTENT_CLARITY\","
                        + "\"status\":\"COMPLETED\",\"score\":88.889}]"
        );
        String selection = PushReportFingerprint.selectionFingerprint(
                PROJECT_ID,
                RUN_ID,
                List.of()
        );

        String baselineFingerprint = PushReportFingerprint.reportFingerprint(
                STRUCTURED_JSON,
                context(1, 1),
                List.of(baseline),
                List.of(),
                selection
        );
        String evaluatorResultsFingerprint =
                PushReportFingerprint.reportFingerprint(
                        STRUCTURED_JSON,
                        context(1, 1),
                        List.of(withEvaluatorResults),
                        List.of(),
                        selection
                );

        assertThat(evaluatorResultsFingerprint)
                .isNotEqualTo(baselineFingerprint);
    }

    @Test
    void correctedStructuredFingerprintCoversSafeEvaluatorProjection() {
        ExportRow source = exportRow(
                FIRST_ROW_ID,
                FIRST_INITIAL_EVALUATION_ID,
                1,
                "a".repeat(64),
                "WARN",
                new BigDecimal("74.500")
        );
        ExportRow firstResult = withEvaluatorResults(
                source,
                "[{\"evaluatorCode\":\"CONTENT_CLARITY\","
                        + "\"status\":\"COMPLETED\",\"score\":88.889}]"
        );
        ExportRow changedResult = withEvaluatorResults(
                source,
                "[{\"evaluatorCode\":\"CONTENT_CLARITY\","
                        + "\"status\":\"COMPLETED\",\"score\":77.778}]"
        );
        CorrectedSelection corrected = correctedSelection(
                FIRST_ROW_ID,
                FIRST_CORRECTED_EVALUATION_ID,
                1,
                "c".repeat(64),
                "PASS",
                new BigDecimal("88.0")
        );
        String selection = selectionFingerprint(List.of(corrected));

        String firstFingerprint = PushReportFingerprint.reportFingerprint(
                STRUCTURED_JSON,
                context(1, 1),
                List.of(firstResult),
                List.of(corrected),
                selection
        );
        String changedFingerprint = PushReportFingerprint.reportFingerprint(
                STRUCTURED_JSON,
                context(1, 1),
                List.of(changedResult),
                List.of(corrected),
                selection
        );

        assertThat(changedFingerprint).isNotEqualTo(firstFingerprint);
    }

    private static ExportRunContext context(
            long decisionVersion,
            int totalRows
    ) {
        return new ExportRunContext(
                PROJECT_ID,
                RUN_ID,
                "e".repeat(64),
                "AVAILABLE",
                new ColumnMapping("user_id", "title", "description"),
                decisionVersion,
                totalRows,
                7,
                "f".repeat(64)
        );
    }

    private static ExportRow exportRow(
            UUID rowId,
            UUID evaluationId,
            int rowNumber,
            String contentHash,
            String verdict,
            BigDecimal score
    ) {
        return new ExportRow(
                rowId,
                rowId,
                evaluationId,
                rowNumber,
                "1".repeat(64),
                contentHash,
                verdict,
                verdict,
                score,
                "MEDIUM",
                List.of("PUSH_B", "PUSH_A"),
                "[{\"code\":\"PUSH_A\"}]",
                List.of(
                        "FIX_LANGUAGE_OR_GRAMMAR",
                        "ALIGN_TITLE_AND_BODY"
                ),
                "Recommendation",
                "[]",
                List.of("PROMO"),
                null,
                !"PASS".equals(verdict),
                7,
                "rules-v1",
                "capability-v1",
                "2".repeat(64),
                "recommendations-v1"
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

    private static CorrectedSelection correctedSelection(
            UUID rowId,
            UUID evaluationId,
            int rowNumber,
            String contentHash,
            String verdict,
            BigDecimal score
    ) {
        return new CorrectedSelection(
                rowId,
                rowId,
                evaluationId,
                UUID.nameUUIDFromBytes(
                        ("revision-" + rowId).getBytes(StandardCharsets.UTF_8)
                ),
                UUID.nameUUIDFromBytes(
                        ("artifact-" + rowId).getBytes(StandardCharsets.UTF_8)
                ),
                rowNumber,
                contentHash,
                verdict,
                score,
                "LOW",
                List.of("PUSH_C"),
                List.of("VERIFY_OR_REMOVE_CLAIM"),
                7,
                "rules-v2",
                "capability-v2",
                "3".repeat(64),
                "recommendations-v2"
        );
    }

    private static String selectionFingerprint(
            List<CorrectedSelection> selections
    ) {
        return PushReportFingerprint.selectionFingerprint(
                PROJECT_ID,
                RUN_ID,
                selections.stream()
                        .map(selection -> new ExportSelection(
                                selection.rowId(),
                                selection.rowEvaluationId()
                        ))
                        .toList()
        );
    }
}
