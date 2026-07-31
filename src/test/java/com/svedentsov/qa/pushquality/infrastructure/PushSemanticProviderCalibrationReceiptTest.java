package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.OracleMismatchDiagnostic;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.OracleMismatchDimension;
import com.svedentsov.qa.pushquality.application
        .PushSemanticProviderCalibrationRunner.OracleMismatchDiagnostics;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticProviderCalibrationReceiptTest {

    @Test
    void formatsBoundedTypedDiagnosticsWithoutEvidenceText() {
        String expectedCode = "STATUS=COMPLETED"
                + "|SIGNALS=[TITLE_BODY_CONTRADICTION]"
                + "|EVIDENCE=DESCRIPTION:12-27:LENGTH=15:DIGEST="
                + "a".repeat(64);
        String actualCode = "STATUS=COMPLETED"
                + "|SIGNALS=[TITLE_BODY_CONTRADICTION]"
                + "|EVIDENCE=TITLE:12-24:LENGTH=12:DIGEST="
                + "b".repeat(64);
        var diagnostic = new OracleMismatchDiagnostic(
                "cal-0004",
                1,
                List.of(
                        OracleMismatchDimension.EVIDENCE_FIELD,
                        OracleMismatchDimension.EVIDENCE_SPAN
                ),
                expectedCode,
                actualCode
        );
        var diagnostics = new OracleMismatchDiagnostics(
                1,
                List.of(diagnostic)
        );
        var receipt =
                new PushSemanticProviderCalibrationLiveMain.TaskEvidence(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                "COMPLETED",
                false,
                false,
                true,
                List.of(),
                false,
                false,
                false,
                "NONE",
                "NONE",
                List.of("cal-0004"),
                List.of("cal-0004"),
                diagnostics,
                "language:TITLE_BODY_CONTRADICTION",
                80,
                16,
                1
        );

        String formatted =
                PushSemanticProviderCalibrationLiveMain.format(receipt);

        assertThat(formatted)
                .contains(
                        "oracleMismatchDiagnostics="
                                + "total:1,truncated:false"
                )
                .contains(
                        "cal-0004#r1:"
                                + "[EVIDENCE_FIELD+EVIDENCE_SPAN]"
                )
                .contains(expectedCode)
                .contains(actualCode)
                .doesNotContain("начнётся завтра", "уже началось");
    }
}
