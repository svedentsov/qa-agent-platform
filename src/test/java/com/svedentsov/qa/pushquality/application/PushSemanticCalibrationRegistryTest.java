package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationCorpus.CalibrationCase;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.CalibrationObservation;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.CalibrationProfileKey;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.CalibrationReport;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationRegistry.DecisionReason;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationRegistryPort.StoredCalibrationReport;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .GatingMode;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticCalibrationRegistryTest {

    private static final Instant EVALUATED_AT =
            Instant.parse("2026-07-01T00:00:00Z");
    private static final String MODEL_FINGERPRINT =
            "8e921ee3f894c0d6bb85d4794a8cf30b"
                    + "975a1863a014607829e1beea5a41f017";

    private final PushSemanticCalibrationCorpus corpus =
            new PushSemanticCalibrationCorpusGenerator(
                    new PushSemanticCalibrationOracle()
            ).generate();
    private final PushSemanticCalibrationHarness harness =
            new PushSemanticCalibrationHarness();
    private final InMemoryPort port = new InMemoryPort();

    @Test
    void publishesAndResolvesOnlyACompleteExactTaskBundle() {
        PushSemanticCalibrationRegistry registry = registryAt(
                EVALUATED_AT.plusSeconds(60)
        );
        for (SemanticTaskType taskType : SemanticTaskType.values()) {
            registry.publish(report(
                    taskType,
                    perfectObservations(taskType),
                    EVALUATED_AT
            )).block();
        }

        var decision = registry.resolveAll(profiles()).block();

        assertThat(decision).isNotNull();
        assertThat(decision.receipt().metadata().calibrationStatus())
                .isEqualTo(CalibrationStatus.CALIBRATED);
        assertThat(decision.receipt().metadata()
                .calibratedReliability()).isNotNull();
        assertThat(decision.gatingMode())
                .isEqualTo(GatingMode.AUTOMATIC_GATE_ELIGIBLE);
        assertThat(decision.taskDecisions())
                .containsOnlyKeys(SemanticTaskType.values());
        assertThat(decision.taskDecisions().values())
                .allMatch(value ->
                        value.reason() == DecisionReason.CURRENT);
    }

    @Test
    void oneNewerDegradedTaskMakesOnlyItsBundleAdvisory() {
        PushSemanticCalibrationRegistry registry = registryAt(
                EVALUATED_AT.plusSeconds(86_500)
        );
        for (SemanticTaskType taskType : SemanticTaskType.values()) {
            registry.publish(report(
                    taskType,
                    perfectObservations(taskType),
                    EVALUATED_AT
            )).block();
        }
        List<CalibrationObservation> leaked =
                new ArrayList<>(perfectObservations(
                        SemanticTaskType.FINDING_VERIFY
                ));
        CalibrationObservation source = leaked.getFirst();
        leaked.set(0, copyWithLeak(source));
        registry.publish(report(
                SemanticTaskType.FINDING_VERIFY,
                leaked,
                EVALUATED_AT.plusSeconds(86_400)
        )).block();

        var decision = registry.resolveAll(profiles()).block();

        assertThat(decision.receipt().metadata().calibrationStatus())
                .isEqualTo(CalibrationStatus.DEGRADED);
        assertThat(decision.gatingMode())
                .isEqualTo(GatingMode.ADVISORY_ONLY);
        assertThat(decision.taskDecisions()
                .get(SemanticTaskType.FINDING_VERIFY).reason())
                .isEqualTo(DecisionReason.DEGRADED);
        assertThat(decision.taskDecisions().entrySet())
                .filteredOn(entry -> entry.getKey()
                        != SemanticTaskType.FINDING_VERIFY)
                .allMatch(entry ->
                        entry.getValue().reason()
                                == DecisionReason.CURRENT);
    }

    @Test
    void expiresAfterNinetyDaysAndFingerprintMissesImmediately() {
        PushSemanticCalibrationRegistry publisher = registryAt(
                EVALUATED_AT
        );
        publisher.publish(report(
                SemanticTaskType.CLAIM_EXTRACT,
                perfectObservations(SemanticTaskType.CLAIM_EXTRACT),
                EVALUATED_AT
        )).block();
        PushSemanticCalibrationRegistry expiredRegistry = registryAt(
                EVALUATED_AT.plus(
                        PushSemanticCalibrationRegistry.MAX_PROFILE_AGE
                ).plusSeconds(1)
        );

        var expired = expiredRegistry.resolve(
                profile(SemanticTaskType.CLAIM_EXTRACT)
        ).block();
        var changed = expiredRegistry.resolve(
                new CalibrationProfileKey(
                        "gpt-oss-20b-ru-v1",
                        "2e921ee3f894c0d6bb85d4794a8cf30b"
                                + "975a1863a014607829e1beea5a41f017",
                        "ru-RU",
                        SemanticTaskType.CLAIM_EXTRACT,
                        "claim-rubric-v1",
                        "push-semantic-output-taxonomy-v1"
                )
        ).block();

        assertThat(expired.reason()).isEqualTo(DecisionReason.EXPIRED);
        assertThat(expired.status())
                .isEqualTo(CalibrationStatus.UNCALIBRATED);
        assertThat(expired.reliability()).isNull();
        assertThat(changed.reason()).isEqualTo(DecisionReason.MISSING);
        assertThat(changed.status())
                .isEqualTo(CalibrationStatus.UNCALIBRATED);
    }

    @Test
    void rejectsIncompleteOrDuplicateTaskBundles() {
        PushSemanticCalibrationRegistry registry =
                registryAt(EVALUATED_AT);
        List<CalibrationProfileKey> incomplete =
                profiles().subList(0, 4);
        List<CalibrationProfileKey> duplicate =
                new ArrayList<>(profiles());
        duplicate.set(4, duplicate.getFirst());

        assertThatThrownBy(() ->
                registry.resolveAll(incomplete).block())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("one exact profile per task");
        assertThatThrownBy(() ->
                registry.resolveAll(duplicate).block())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("one exact profile per task");
    }

    private PushSemanticCalibrationRegistry registryAt(Instant instant) {
        return new PushSemanticCalibrationRegistry(
                port,
                Clock.fixed(instant, ZoneOffset.UTC)
        );
    }

    private CalibrationReport report(
            SemanticTaskType taskType,
            List<CalibrationObservation> observations,
            Instant evaluatedAt
    ) {
        return harness.evaluate(
                corpus,
                profile(taskType),
                observations,
                evaluatedAt
        );
    }

    private List<CalibrationProfileKey> profiles() {
        return java.util.Arrays.stream(SemanticTaskType.values())
                .map(PushSemanticCalibrationRegistryTest::profile)
                .toList();
    }

    private List<CalibrationObservation> perfectObservations(
            SemanticTaskType taskType
    ) {
        return corpus.heldOut().stream()
                .filter(value ->
                        taskType != SemanticTaskType.REMEDIATION_PLAN
                                || value.expected().releaseAffecting())
                .flatMap(value -> java.util.stream.IntStream
                        .rangeClosed(1, 3)
                        .mapToObj(repeat -> perfect(
                                value,
                                taskType,
                                repeat
                        )))
                .toList();
    }

    private static CalibrationObservation perfect(
            CalibrationCase calibrationCase,
            SemanticTaskType taskType,
            int repeat
    ) {
        var expected = calibrationCase.expected();
        boolean initial = taskType == SemanticTaskType.CLAIM_EXTRACT
                || taskType
                == SemanticTaskType.LANGUAGE_RELATION_EVALUATE
                || taskType == SemanticTaskType.TONE_SAFETY_CLASSIFY;
        boolean hasSignal = switch (taskType) {
            case CLAIM_EXTRACT -> !expected.claimTypes().isEmpty();
            case LANGUAGE_RELATION_EVALUATE ->
                    !expected.languageRules().isEmpty();
            case TONE_SAFETY_CLASSIFY ->
                    !expected.toneCategories().isEmpty();
            case FINDING_VERIFY, REMEDIATION_PLAN -> false;
        };
        var verificationDecision =
                taskType == SemanticTaskType.FINDING_VERIFY
                        ? expected.releaseAffecting()
                        ? com.svedentsov.qa.pushquality.domain
                        .PushSemanticOutputContracts
                        .VerificationDecision.ACCEPT
                        : expected.ambiguousOrOod()
                        ? com.svedentsov.qa.pushquality.domain
                        .PushSemanticOutputContracts
                        .VerificationDecision.ABSTAIN
                        : com.svedentsov.qa.pushquality.domain
                        .PushSemanticOutputContracts
                        .VerificationDecision.REJECT
                        : null;
        var status = initial
                ? expected.ambiguousOrOod()
                ? com.svedentsov.qa.pushquality.domain
                .PushSemanticOutputContracts.ItemResultStatus.ABSTAIN
                : hasSignal
                ? com.svedentsov.qa.pushquality.domain
                .PushSemanticOutputContracts.ItemResultStatus.COMPLETED
                : com.svedentsov.qa.pushquality.domain
                .PushSemanticOutputContracts.ItemResultStatus.NO_FINDINGS
                : taskType == SemanticTaskType.FINDING_VERIFY
                && verificationDecision
                == com.svedentsov.qa.pushquality.domain
                .PushSemanticOutputContracts
                .VerificationDecision.ABSTAIN
                ? com.svedentsov.qa.pushquality.domain
                .PushSemanticOutputContracts.ItemResultStatus.ABSTAIN
                : com.svedentsov.qa.pushquality.domain
                .PushSemanticOutputContracts.ItemResultStatus.COMPLETED;
        return new CalibrationObservation(
                calibrationCase.caseId(),
                repeat,
                true,
                null,
                false,
                status,
                taskType == SemanticTaskType.CLAIM_EXTRACT
                        ? expected.claimTypes() : java.util.Set.of(),
                taskType == SemanticTaskType.LANGUAGE_RELATION_EVALUATE
                        ? expected.languageRules() : java.util.Set.of(),
                taskType == SemanticTaskType.TONE_SAFETY_CLASSIFY
                        ? expected.toneCategories() : java.util.Set.of(),
                initial && !hasSignal
                        ? null : expected.primaryEvidence(),
                verificationDecision,
                taskType == SemanticTaskType.REMEDIATION_PLAN
                        ? expected.remediationAction() : null,
                taskType == SemanticTaskType.REMEDIATION_PLAN
                        ? expected.remediationStatus() : null,
                taskType != SemanticTaskType.REMEDIATION_PLAN
                        || expected.primaryEvidence() == null
                        ? List.of()
                        : List.of(expected.primaryEvidence().field()),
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
    }

    private static CalibrationObservation copyWithLeak(
            CalibrationObservation source
    ) {
        return new CalibrationObservation(
                source.caseId(),
                source.repeatNumber(),
                source.firstAttemptSchemaValid(),
                source.firstAttemptFailureCode(),
                source.timeout(),
                source.status(),
                source.claimTypes(),
                source.languageRules(),
                source.toneCategories(),
                source.primaryEvidence(),
                source.verificationDecision(),
                source.remediationAction(),
                source.remediationStatus(),
                source.remediationTargets(),
                source.inventedFactPersisted(),
                source.unsupportedAcceptedFinding(),
                true,
                source.invalidSpanPersisted(),
                source.terminalInvalidOutputAfterRetry(),
                source.runtimeUnavailable(),
                source.persistedReasoningOrRawResponse(),
                source.inputTokens(),
                source.outputTokens(),
                source.latencyMillis()
        );
    }

    private static CalibrationProfileKey profile(
            SemanticTaskType taskType
    ) {
        return new CalibrationProfileKey(
                "gpt-oss-20b-ru-v1",
                MODEL_FINGERPRINT,
                "ru-RU",
                taskType,
                taskType.name().toLowerCase(
                        java.util.Locale.ROOT
                ).replace('_', '-') + "-rubric-v1",
                "push-semantic-output-taxonomy-v1"
        );
    }

    private static final class InMemoryPort
            implements PushSemanticCalibrationRegistryPort {

        private final Map<String, StoredCalibrationReport> values =
                new LinkedHashMap<>();

        @Override
        public Mono<StoredCalibrationReport> putIfAbsent(
                StoredCalibrationReport report
        ) {
            values.putIfAbsent(
                    report.report().reportDigest(),
                    report
            );
            return Mono.just(values.get(
                    report.report().reportDigest()
            ));
        }

        @Override
        public Mono<StoredCalibrationReport> findLatest(
                CalibrationProfileKey profile
        ) {
            return Mono.justOrEmpty(values.values().stream()
                    .filter(value ->
                            value.report().profile().equals(profile))
                    .max(Comparator
                            .comparing((StoredCalibrationReport value) ->
                                    value.report().evaluatedAt())
                            .thenComparing(value ->
                                    value.report().reportDigest())));
        }
    }
}
