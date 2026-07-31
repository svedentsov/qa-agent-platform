package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticOllamaCapabilityProbe.CapabilityDecision;
import com.svedentsov.qa.pushquality.application
        .PushSemanticOllamaCapabilityProbe.ProbeMismatch;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .GatingMode;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushRowSemanticVersionPinProviderTest {

    @Test
    void freezesExactCompatibleRuntimeFacts() {
        PushSemanticOllamaCapabilityProbe capabilities =
                mock(PushSemanticOllamaCapabilityProbe.class);
        String fingerprint = "a".repeat(64);
        when(capabilities.probe()).thenReturn(Mono.just(
                new CapabilityDecision(
                        PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,
                        true,
                        CalibrationStatus.UNCALIBRATED,
                        GatingMode.ADVISORY_ONLY,
                        List.of(),
                        fingerprint
                )
        ));

        var snapshot = new PushRowSemanticVersionPinProvider(
                capabilities
        ).capture().block();

        assertThat(snapshot).isNotNull();
        assertThat(snapshot.available()).isTrue();
        assertThat(snapshot.promptVersion())
                .isEqualTo(PushRowSemanticRuntimeService
                        .INITIAL_PROMPT_SET_VERSION);
        assertThat(snapshot.modelFingerprint())
                .isEqualTo(fingerprint);
        assertThat(snapshot.modelCapabilityProfileVersion())
                .isEqualTo(
                        PushSemanticOllamaCapabilityProbe.PROFILE_VERSION
                );
    }

    @Test
    void unavailableRuntimeProducesCompleteNullFailClosedPins() {
        PushSemanticOllamaCapabilityProbe capabilities =
                mock(PushSemanticOllamaCapabilityProbe.class);
        when(capabilities.probe()).thenReturn(Mono.just(
                new CapabilityDecision(
                        PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,
                        false,
                        CalibrationStatus.UNCALIBRATED,
                        GatingMode.ADVISORY_ONLY,
                        List.of(ProbeMismatch.PROBE_UNAVAILABLE),
                        null
                )
        ));

        var snapshot = new PushRowSemanticVersionPinProvider(
                capabilities
        ).capture().block();

        assertThat(snapshot).isNotNull();
        assertThat(snapshot.available()).isFalse();
        assertThat(snapshot.promptVersion()).isNull();
        assertThat(snapshot.rubricVersion()).isNull();
        assertThat(snapshot.modelFingerprint()).isNull();
        assertThat(snapshot.recommendationPolicyVersion())
                .isEqualTo("push-remediation-v1");
    }
}
