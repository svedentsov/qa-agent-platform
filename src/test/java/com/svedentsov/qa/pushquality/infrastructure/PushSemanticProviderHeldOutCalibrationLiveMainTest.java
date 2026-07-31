package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.OracleMismatchDiagnostic;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.OracleMismatchDimension;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticProviderHeldOutCalibrationLiveMainTest {

    @Test
    void formatsOnlySafeMismatchMetadata() {
        var diagnostic = new OracleMismatchDiagnostic(
                "cal-0701",
                2,
                List.of(
                        OracleMismatchDimension.SIGNAL_SET,
                        OracleMismatchDimension.EVIDENCE_SPAN
                ),
                "TITLE_BODY_CONTRADICTION",
                "UNNATURAL_LANGUAGE"
        );

        assertThat(PushSemanticProviderHeldOutCalibrationLiveMain.format(
                diagnostic
        )).isEqualTo(
                "MISMATCH|caseId=cal-0701|repeat=2"
                        + "|dimensions=[SIGNAL_SET,EVIDENCE_SPAN]"
                        + "|expected=TITLE_BODY_CONTRADICTION"
                        + "|actual=UNNATURAL_LANGUAGE"
        );
    }
}
