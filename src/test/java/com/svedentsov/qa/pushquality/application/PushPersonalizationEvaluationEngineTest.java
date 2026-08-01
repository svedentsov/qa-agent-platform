package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ActionMetadata;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .Experiment;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ExperimentArm;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ExperimentPayload;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OutcomeType;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PersonalizationAction;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PolicyKind;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .RelevanceObservation;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ReportStatus;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .UserContextPayload;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .UserContextSnapshot;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushPersonalizationEvaluationEngineTest {

    private static final Instant START =
            Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant END =
            Instant.parse("2027-01-01T00:00:00Z");
    private static final Instant NOW =
            Instant.parse("2026-07-01T00:00:00Z");
    private static final String HASH = "a".repeat(64);
    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID ACTION_ID = UUID.randomUUID();

    private final PushPersonalizationEvaluationEngine engine =
            new PushPersonalizationEvaluationEngine();

    @Test
    void suppressionMakesSendIneligibleAndSelectsNoSendWithExactPropensity() {
        UserContextSnapshot context = context(
                List.of("GROCERY"),
                true
        );
        PersonalizationAction action = action(
                ACTION_ID,
                List.of("GROCERY")
        );

        var decision = engine.decide(
                UUID.randomUUID(),
                context,
                experiment(),
                Map.of(ACTION_ID, action),
                null,
                "b".repeat(64),
                NOW
        );

        assertThat(decision.noSend()).isTrue();
        assertThat(decision.selectedActionRef()).isEqualTo("NO_SEND");
        assertThat(decision.selectionPropensity())
                .isEqualByComparingTo(BigDecimal.ONE);
        assertThat(decision.policyKind())
                .isEqualTo(PolicyKind.RANDOMIZED_EXPERIMENT);
        assertThat(decision.actions())
                .filteredOn(item -> !item.noSend())
                .singleElement()
                .satisfies(item -> {
                    assertThat(item.eligible()).isFalse();
                    assertThat(item.selectionPropensity())
                            .isEqualByComparingTo(BigDecimal.ZERO);
                    assertThat(item.relevance().reasonCodes())
                            .contains("MARKETING_SUPPRESSED");
                });
    }

    @Test
    void randomizedExperimentLogsEveryEligiblePropensitySummingToOne() {
        var decision = engine.decide(
                UUID.randomUUID(),
                context(List.of("GROCERY"), false),
                experiment(),
                Map.of(ACTION_ID, action(
                        ACTION_ID,
                        List.of("GROCERY")
                )),
                null,
                "b".repeat(64),
                NOW
        );

        assertThat(decision.actions()).hasSize(2);
        assertThat(decision.actions())
                .extracting(item -> item.selectionPropensity())
                .containsExactly(
                        new BigDecimal("0.9"),
                        new BigDecimal("0.1")
                );
        assertThat(decision.actions().stream()
                .map(item -> item.selectionPropensity())
                .reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    void shuffleTestDetectsMatchedTopicSignal() {
        List<RelevanceObservation> observations = new ArrayList<>();
        for (int index = 0; index < 20; index++) {
            String topic = "TOPIC_" + index;
            observations.add(new RelevanceObservation(
                    contextPayload(List.of(topic), false),
                    metadata(List.of(topic)),
                    true
            ));
        }

        var report = engine.shuffleTest(
                observations,
                1_000,
                42L,
                NOW
        );

        assertThat(report.status()).isEqualTo(ReportStatus.READY);
        assertThat(report.observedMean())
                .isGreaterThan(report.shuffledMean());
        assertThat(report.meanDifference()).isPositive();
    }

    private static Experiment experiment() {
        return new Experiment(
                UUID.randomUUID(),
                PROJECT_ID,
                1,
                new ExperimentPayload(
                        "push-personalization-experiment-v1",
                        "TEST_HOLDOUT",
                        "Test holdout",
                        OutcomeType.CONVERSION,
                        50,
                        START,
                        END,
                        List.of(
                                new ExperimentArm(
                                        "TREATMENT",
                                        ACTION_ID,
                                        false,
                                        9_000
                                ),
                                new ExperimentArm(
                                        "HOLDOUT",
                                        null,
                                        true,
                                        1_000
                                )
                        )
                ),
                HASH,
                "test",
                START
        );
    }

    private static UserContextSnapshot context(
            List<String> topics,
            boolean suppressed
    ) {
        return new UserContextSnapshot(
                UUID.randomUUID(),
                PROJECT_ID,
                1,
                "c".repeat(64),
                contextPayload(topics, suppressed),
                "d".repeat(64),
                "test",
                START,
                END
        );
    }

    private static UserContextPayload contextPayload(
            List<String> topics,
            boolean suppressed
    ) {
        return new UserContextPayload(
                "push-user-context-v1",
                "ru-RU",
                List.of("LOYAL"),
                topics,
                List.of(),
                List.of("MARKETING_ALLOWED"),
                Map.of(),
                suppressed
        );
    }

    private static PersonalizationAction action(
            UUID id,
            List<String> topics
    ) {
        return new PersonalizationAction(
                id,
                PROJECT_ID,
                1,
                "action." + id,
                UUID.randomUUID(),
                "e".repeat(64),
                metadata(topics),
                "f".repeat(64),
                "test",
                START
        );
    }

    private static ActionMetadata metadata(List<String> topics) {
        return new ActionMetadata(
                "push-personalization-action-v1",
                "ru-RU",
                topics,
                List.of("LOYAL"),
                List.of("MARKETING_ALLOWED"),
                Map.of()
        );
    }
}
