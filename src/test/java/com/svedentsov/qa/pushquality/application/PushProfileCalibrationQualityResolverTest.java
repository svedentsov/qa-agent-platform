package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .CheckType;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ProfilePromptSnapshot;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CalibrationJobView;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptSource;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticVersionSnapshot;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushProfileCalibrationQualityResolverTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID PROMPT_VERSION_ID = UUID.fromString(
            "50000000-0000-0000-0000-000000000001"
    );
    private static final Instant NOW =
            Instant.parse("2026-08-03T01:00:00Z");
    private static final String MODEL_FINGERPRINT = "a".repeat(64);

    @Test
    void reusesOnlyExactUnexpiredEvidenceAcrossDraftVersions() {
        var versions = mock(PushRowSemanticVersionPinProvider.class);
        var calibrations = mock(PushProfileCalibrationPort.class);
        var fingerprints = new PushProfileCalibrationFingerprintFactory();
        var exact = prompt("b".repeat(64));
        String exactFingerprint = fingerprints.taskFingerprint(
                fingerprints.binding(exact),
                MODEL_FINGERPRINT,
                "ru-RU"
        );
        var passed = mock(CalibrationJobView.class);
        when(passed.qualityState())
                .thenReturn(PromptQualityState.CALIBRATED);
        when(versions.capture()).thenReturn(Mono.just(runtime()));
        when(calibrations.findCurrentPassed(
                eq(PROJECT_ID),
                eq(SemanticTaskType.CLAIM_EXTRACT),
                anyString(),
                eq(NOW)
        )).thenReturn(Mono.empty());
        when(calibrations.findCurrentPassed(
                PROJECT_ID,
                SemanticTaskType.CLAIM_EXTRACT,
                exactFingerprint,
                NOW
        )).thenReturn(Mono.just(passed));
        var resolver = new PushProfileCalibrationQualityResolver(
                versions,
                calibrations,
                fingerprints,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );

        var inherited = resolver.overlay(
                PROJECT_ID,
                List.of(exact)
        ).block();
        var changed = resolver.overlay(
                PROJECT_ID,
                List.of(prompt("c".repeat(64)))
        ).block();

        assertThat(inherited).singleElement().satisfies(snapshot -> {
            assertThat(snapshot.qualityState())
                    .isEqualTo(PromptQualityState.CALIBRATED);
            assertThat(snapshot.promptVersionId())
                    .isEqualTo(PROMPT_VERSION_ID);
        });
        assertThat(changed).singleElement().satisfies(snapshot ->
                assertThat(snapshot.qualityState())
                        .isEqualTo(PromptQualityState.NEEDS_CHECK));
    }

    private static ProfilePromptSnapshot prompt(String digest) {
        return new ProfilePromptSnapshot(
                CheckType.CLAIMS,
                PromptSource.DRAFT_VERSION,
                PROMPT_VERSION_ID,
                2,
                null,
                digest,
                PromptQualityState.NEEDS_CHECK,
                PushProfilePromptCompilerTest.compiler().protection(
                        SemanticTaskType.CLAIM_EXTRACT
                )
        );
    }

    private static SemanticVersionSnapshot runtime() {
        return new SemanticVersionSnapshot(
                "prompt-v1",
                "rubric-v1",
                "capability-v1",
                MODEL_FINGERPRINT,
                "calibration-v1",
                "remediation-v1"
        );
    }
}
