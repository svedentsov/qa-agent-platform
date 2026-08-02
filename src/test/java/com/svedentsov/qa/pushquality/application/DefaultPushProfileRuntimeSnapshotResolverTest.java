package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfilePromptRunLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .PublishedPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CalibrationAggregate;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CalibrationJobView;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CheckKind;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .ExposureState;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .JobStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .PromptBinding;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptProtection;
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
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain
        .PushProfileCalibrationContracts.CONTRACT_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushProfilePromptContracts.MAX_PROMPT_CHARACTERS;
import static com.svedentsov.qa.pushquality.domain
        .PushProfilePromptContracts.PROMPT_TOKEN_BUDGET;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DefaultPushProfileRuntimeSnapshotResolverTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "71000000-0000-0000-0000-000000000001"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "71000000-0000-0000-0000-000000000002"
    );
    private static final UUID FAMILY_ID = UUID.fromString(
            "71000000-0000-0000-0000-000000000003"
    );
    private static final UUID DRAFT_ID = UUID.fromString(
            "71000000-0000-0000-0000-000000000004"
    );
    private static final String LOCALE = "ru-RU";
    private static final String MODEL_FINGERPRINT = "a".repeat(64);
    private static final Instant CAPTURED_AT = Instant.parse(
            "2026-08-03T10:15:30Z"
    );
    private static final PushProfileCalibrationFingerprintFactory FINGERPRINTS =
            new PushProfileCalibrationFingerprintFactory();

    @Test
    void exactFiveCurrentAcceptanceReportsEnableDecisionAuthority() {
        List<PublishedPromptLineage> prompts = publishedPrompts();
        Map<SemanticTaskType, CalibrationJobView> jobs = jobs(prompts);
        DefaultPushProfileRuntimeSnapshotResolver resolver = resolver(jobs);

        StepVerifier.create(resolver.resolve(
                        PROJECT_ID,
                        profile("DECISION", prompts),
                        LOCALE,
                        runtime(),
                        CAPTURED_AT
                ))
                .assertNext(snapshot -> {
                    assertThat(snapshot.managed()).isTrue();
                    assertThat(snapshot.requestedAiMode())
                            .isEqualTo("DECISION");
                    assertThat(snapshot.effectiveAiMode())
                            .isEqualTo("DECISION");
                    assertThat(snapshot.automaticGateEligible()).isTrue();
                    assertThat(snapshot.prompts()).hasSize(5);
                    assertThat(snapshot.prompts())
                            .allSatisfy(lineage -> {
                                CalibrationJobView job = jobs.get(
                                        lineage.prompt().taskType()
                                );
                                assertThat(lineage.qualityStateAtStart())
                                        .isEqualTo(
                                                PromptQualityState.CALIBRATED
                                        );
                                assertThat(lineage.calibrationJobId())
                                        .isEqualTo(job.id());
                                assertThat(lineage.calibrationReportDigest())
                                        .isEqualTo(
                                                job.aggregate().reportDigest()
                                        );
                                assertThat(lineage.prompt())
                                        .isEqualTo(job.prompt());
                            });
                })
                .verifyComplete();
    }

    @Test
    void oneMissingCurrentReportDowngradesTheWholeProfileToAdvisory() {
        List<PublishedPromptLineage> prompts = publishedPrompts();
        Map<SemanticTaskType, CalibrationJobView> jobs = jobs(prompts);
        jobs.remove(SemanticTaskType.FINDING_VERIFY);

        ProfileRuntimeSnapshot snapshot = resolver(jobs).resolve(
                PROJECT_ID,
                profile("DECISION", prompts),
                LOCALE,
                runtime(),
                CAPTURED_AT
        ).block();

        assertThat(snapshot).isNotNull();
        assertThat(snapshot.effectiveAiMode()).isEqualTo("ADVISORY");
        assertThat(snapshot.automaticGateEligible()).isFalse();
        ProfilePromptRunLineage missing = snapshot.prompts().stream()
                .filter(lineage -> lineage.prompt().taskType()
                        == SemanticTaskType.FINDING_VERIFY)
                .findFirst()
                .orElseThrow();
        assertThat(missing.qualityStateAtStart())
                .isEqualTo(PromptQualityState.NEEDS_CHECK);
        assertThat(missing.calibrationJobId()).isNull();
        assertThat(missing.calibrationReportDigest()).isNull();
    }

    @Test
    void advisoryPolicyNeverGainsAutomaticAuthorityFromCalibration() {
        List<PublishedPromptLineage> prompts = publishedPrompts();

        ProfileRuntimeSnapshot snapshot = resolver(jobs(prompts)).resolve(
                PROJECT_ID,
                profile("ADVISORY", prompts),
                LOCALE,
                runtime(),
                CAPTURED_AT
        ).block();

        assertThat(snapshot).isNotNull();
        assertThat(snapshot.prompts())
                .allSatisfy(lineage -> assertThat(
                        lineage.qualityStateAtStart()
                ).isEqualTo(PromptQualityState.CALIBRATED));
        assertThat(snapshot.effectiveAiMode()).isEqualTo("ADVISORY");
        assertThat(snapshot.automaticGateEligible()).isFalse();
    }

    @Test
    void calibratedLineageCannotOmitItsReliability() {
        PromptBinding prompt = publishedPrompts().getFirst().prompt();

        assertThatThrownBy(() -> new ProfilePromptRunLineage(
                prompt,
                PromptQualityState.CALIBRATED,
                PromptQualityState.CALIBRATED,
                UUID.randomUUID(),
                "1".repeat(64),
                "2".repeat(64),
                "corpus-v1",
                "3".repeat(64),
                "oracle-v1",
                MODEL_FINGERPRINT,
                null,
                CAPTURED_AT.minusSeconds(60),
                CAPTURED_AT.plusSeconds(60)
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lineage is incomplete");
    }

    private static DefaultPushProfileRuntimeSnapshotResolver resolver(
            Map<SemanticTaskType, CalibrationJobView> jobs
    ) {
        PushProfileCalibrationPort calibrations = mock(
                PushProfileCalibrationPort.class
        );
        when(calibrations.findCurrentPassed(
                any(UUID.class),
                any(SemanticTaskType.class),
                any(String.class),
                any(Instant.class)
        )).thenAnswer(invocation -> Mono.justOrEmpty(
                jobs.get(invocation.getArgument(1))
        ));
        return new DefaultPushProfileRuntimeSnapshotResolver(
                calibrations,
                FINGERPRINTS
        );
    }

    private static PublishedProfile profile(
            String aiMode,
            List<PublishedPromptLineage> prompts
    ) {
        return new PublishedProfile(
                PROFILE_ID,
                PROJECT_ID,
                FAMILY_ID,
                7,
                "PUBLISHED",
                "push-evaluation-profile-v2",
                "f".repeat(64),
                aiMode,
                true,
                prompts
        );
    }

    private static List<PublishedPromptLineage> publishedPrompts() {
        PromptProtection protection = new PromptProtection(
                "safety-envelope-v1",
                "rubric-v1",
                "b".repeat(64),
                "schema-v1",
                "c".repeat(64),
                "model-binding-v1",
                List.of("message.title", "message.description"),
                MAX_PROMPT_CHARACTERS,
                PROMPT_TOKEN_BUDGET,
                List.of("NO_TOOLS", "STRICT_SCHEMA")
        );
        return java.util.Arrays.stream(SemanticTaskType.values())
                .map(task -> new PublishedPromptLineage(
                        new PromptBinding(
                                task,
                                PromptSource.BUILT_IN,
                                null,
                                null,
                                "built-in-v1",
                                Integer.toHexString(task.ordinal() + 1)
                                        .repeat(64),
                                protection
                        ),
                        PromptQualityState.CALIBRATED
                ))
                .toList();
    }

    private static Map<SemanticTaskType, CalibrationJobView> jobs(
            List<PublishedPromptLineage> prompts
    ) {
        Map<SemanticTaskType, CalibrationJobView> result = new EnumMap<>(
                SemanticTaskType.class
        );
        for (PublishedPromptLineage published : prompts) {
            PromptBinding prompt = published.prompt();
            String taskFingerprint = FINGERPRINTS.taskFingerprint(
                    prompt,
                    MODEL_FINGERPRINT,
                    LOCALE
            );
            String calibrationFingerprint =
                    FINGERPRINTS.calibrationFingerprint(
                            taskFingerprint,
                            CheckKind.ACCEPTANCE,
                            "corpus-v4",
                            "d".repeat(64),
                            "oracle-v4"
                    );
            result.put(prompt.taskType(), new CalibrationJobView(
                    CONTRACT_VERSION,
                    namedId("job-" + prompt.taskType()),
                    PROJECT_ID,
                    DRAFT_ID,
                    11,
                    FAMILY_ID,
                    CheckKind.ACCEPTANCE,
                    JobStatus.PASSED,
                    prompt,
                    MODEL_FINGERPRINT,
                    taskFingerprint,
                    calibrationFingerprint,
                    "corpus-v4",
                    "d".repeat(64),
                    "oracle-v4",
                    LOCALE,
                    ExposureState.EXPOSED,
                    60,
                    60,
                    aggregate(prompt.taskType()),
                    null,
                    "owner-1",
                    CAPTURED_AT.minusSeconds(3_600),
                    CAPTURED_AT.minusSeconds(3_500),
                    CAPTURED_AT.minusSeconds(60),
                    CAPTURED_AT.plusSeconds(86_400)
            ));
        }
        return result;
    }

    private static CalibrationAggregate aggregate(SemanticTaskType task) {
        return new CalibrationAggregate(
                60,
                0,
                new BigDecimal("0.99"),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                new BigDecimal("0.95"),
                new BigDecimal("0.97"),
                1_200,
                300,
                420,
                Integer.toHexString(task.ordinal() + 10).repeat(64),
                List.of()
        );
    }

    private static SemanticVersionSnapshot runtime() {
        return new SemanticVersionSnapshot(
                "runtime-prompt-v1",
                "runtime-rubric-v1",
                "runtime-model-v1",
                MODEL_FINGERPRINT,
                "runtime-calibration-v1",
                "runtime-remediation-v1"
        );
    }

    private static UUID namedId(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }
}
