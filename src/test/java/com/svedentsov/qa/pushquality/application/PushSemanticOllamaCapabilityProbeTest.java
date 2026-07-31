package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticOllamaCapabilityProbe.ProbeMismatch;
import com.svedentsov.qa.pushquality.application
        .PushSemanticRuntimeCapabilityPort.RuntimeFacts;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .GatingMode;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticOllamaCapabilityProbeTest {

    @Test
    void exactPinnedRuntimePreservesCalibratedAutomaticGating() {
        PushSemanticOllamaCapabilityProbe probe =
                new PushSemanticOllamaCapabilityProbe(
                        ignored -> Mono.just(exactFacts())
                );

        var decision = probe.probe(CalibrationStatus.CALIBRATED)
                .block();

        assertThat(decision).isNotNull();
        assertThat(decision.compatible()).isTrue();
        assertThat(decision.calibrationStatus())
                .isEqualTo(CalibrationStatus.CALIBRATED);
        assertThat(decision.gatingMode())
                .isEqualTo(GatingMode.AUTOMATIC_GATE_ELIGIBLE);
        assertThat(decision.mismatches()).isEmpty();
        assertThat(decision.runtimeFingerprint())
                .matches("[0-9a-f]{64}");
    }

    @Test
    void anyRuntimeMismatchForcesUncalibratedAdvisoryOnly() {
        RuntimeFacts mismatch = new RuntimeFacts(
                "0.18.3",
                "gpt-oss:20b",
                exactFacts().manifestDigest(),
                "gptoss",
                "20.9B",
                "MXFP4",
                131072,
                Set.of("completion", "thinking")
        );
        PushSemanticOllamaCapabilityProbe probe =
                new PushSemanticOllamaCapabilityProbe(
                        ignored -> Mono.just(mismatch)
                );

        var decision = probe.probe(CalibrationStatus.CALIBRATED)
                .block();

        assertThat(decision).isNotNull();
        assertThat(decision.compatible()).isFalse();
        assertThat(decision.calibrationStatus())
                .isEqualTo(CalibrationStatus.UNCALIBRATED);
        assertThat(decision.gatingMode())
                .isEqualTo(GatingMode.ADVISORY_ONLY);
        assertThat(decision.mismatches()).containsExactly(
                ProbeMismatch.RUNTIME_VERSION_MISMATCH,
                ProbeMismatch.CAPABILITY_SET_MISMATCH
        );
    }

    @Test
    void unavailableProbeFailsClosedWithoutEchoingProviderDetails() {
        PushSemanticOllamaCapabilityProbe probe =
                new PushSemanticOllamaCapabilityProbe(
                        ignored -> Mono.error(new IllegalStateException(
                                "private-content-sentinel"
                        ))
                );

        var decision = probe.probe(CalibrationStatus.CALIBRATED)
                .block();

        assertThat(decision).isNotNull();
        assertThat(decision.compatible()).isFalse();
        assertThat(decision.calibrationStatus())
                .isEqualTo(CalibrationStatus.UNCALIBRATED);
        assertThat(decision.gatingMode())
                .isEqualTo(GatingMode.ADVISORY_ONLY);
        assertThat(decision.mismatches())
                .containsExactly(ProbeMismatch.PROBE_UNAVAILABLE);
        assertThat(decision.toString())
                .doesNotContain("private-content-sentinel");
    }

    private static RuntimeFacts exactFacts() {
        return new RuntimeFacts(
                "0.18.2",
                "gpt-oss:20b",
                "sha256:17052f91a42e97930aa6e28a6c6c06a983e6a58dbb00434885a0cf5313e376f7",
                "gptoss",
                "20.9B",
                "MXFP4",
                131072,
                Set.of("completion", "tools", "thinking")
        );
    }
}
