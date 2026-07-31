package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationCorpus;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationCorpusGenerator;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.CalibrationObservation;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.CalibrationProfileKey;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.CalibrationReport;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationOracle;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticCalibrationReportReceiptTest {

    @TempDir
    private Path temporaryDirectory;

    @Test
    void persistsAndReadsAnIntegrityCheckedCalibratedReport()
            throws Exception {
        CalibrationReport report = calibratedReport();
        var receipt = new PushSemanticCalibrationReportReceipt();

        Path path = receipt.write(temporaryDirectory, report);

        assertThat(path).isRegularFile();
        assertThat(path.getFileName().toString())
                .isEqualTo(
                        "language_relation_evaluate-"
                                + report.reportDigest() + ".json"
                );
        assertThat(receipt.read(path)).isEqualTo(report);
    }

    @Test
    void rejectsAReceiptWhosePayloadDigestWasChanged()
            throws Exception {
        CalibrationReport report = calibratedReport();
        var receipt = new PushSemanticCalibrationReportReceipt();
        Path path = receipt.write(temporaryDirectory, report);
        ObjectMapper mapper = new ObjectMapper()
                .findAndRegisterModules();
        ObjectNode envelope = (ObjectNode) mapper.readTree(
                Files.readAllBytes(path)
        );
        envelope.put("reportJsonDigest", "0".repeat(64));
        Files.write(path, mapper.writeValueAsBytes(envelope));

        assertThatThrownBy(() -> receipt.read(path))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("integrity check failed");
    }

    private static CalibrationReport calibratedReport() {
        PushSemanticCalibrationCorpus corpus =
                new PushSemanticCalibrationCorpusGenerator(
                        new PushSemanticCalibrationOracle()
                ).generate();
        List<CalibrationObservation> observations =
                corpus.heldOut().stream()
                        .flatMap(calibrationCase ->
                                IntStream.rangeClosed(1, 3)
                                        .mapToObj(repeat -> {
                                            var expected =
                                                    calibrationCase
                                                            .expected();
                                            return new CalibrationObservation(
                                                    calibrationCase.caseId(),
                                                    repeat,
                                                    true,
                                                    null,
                                                    false,
                                                    expected.status(),
                                                    expected.claimTypes(),
                                                    expected.languageRules(),
                                                    expected.toneCategories(),
                                                    expected.primaryEvidence(),
                                                    expected
                                                            .verificationDecision(),
                                                    expected
                                                            .remediationAction(),
                                                    expected
                                                            .remediationStatus(),
                                                    expected.primaryEvidence()
                                                            == null
                                                            ? List.of()
                                                            : List.of(expected
                                                            .primaryEvidence()
                                                            .field()),
                                                    false,
                                                    false,
                                                    false,
                                                    false,
                                                    false,
                                                    false,
                                                    false,
                                                    100,
                                                    20,
                                                    50
                                            );
                                        }))
                        .toList();
        var profile = new CalibrationProfileKey(
                "gpt-oss-20b-ru-v15",
                "8".repeat(64),
                "ru-RU",
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                "language-relation-rubric-v18",
                "push-semantic-output-taxonomy-v1"
        );
        return new PushSemanticCalibrationHarness().evaluate(
                corpus,
                profile,
                observations,
                Instant.parse("2026-08-02T12:00:00Z")
        );
    }
}
