package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure
        .FailureKind;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ActionMetadata;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .Experiment;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ExperimentArm;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ExperimentPayload;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OfflinePolicyEvaluationRequest;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OutcomeType;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OutcomeEvent;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PersonalizationAction;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PersonalizationDecision;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PublishUserContextCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .RecordOutcomeCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .RecordSendEventCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .SendEvent;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .SendEventType;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .TargetPolicyWeight;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .UserContextPayload;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .UserContextSnapshot;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushPersonalizationServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID EXPERIMENT_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID ACTION_ID = UUID.fromString(
            "30000000-0000-0000-0000-000000000001"
    );
    private static final UUID CONTEXT_ID = UUID.fromString(
            "40000000-0000-0000-0000-000000000001"
    );
    private static final UUID DECISION_ID = UUID.fromString(
            "50000000-0000-0000-0000-000000000001"
    );
    private static final Instant NOW =
            Instant.parse("2026-07-30T08:00:00Z");

    private PushProjectScopeAuthorizer authorizer;
    private PushPersonalizationPort persistence;
    private PushPersonalizationService service;

    @BeforeEach
    void setUp() {
        authorizer = mock(PushProjectScopeAuthorizer.class);
        persistence = mock(PushPersonalizationPort.class);
        when(authorizer.requireProjectAccess(PROJECT_ID))
                .thenReturn(Mono.just(RequestIdentity.authenticated(
                        "owner",
                        "auth0|owner",
                        List.of("USER"),
                        List.of(),
                        List.of(PROJECT_ID.toString()),
                        List.of()
                )));
        service = new PushPersonalizationService(
                authorizer,
                persistence,
                new PushPersonalizationEvaluationEngine(),
                new PushPersonalizationAnalyticsEngine(),
                new ObjectMapper().findAndRegisterModules(),
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void contextSnapshotFingerprintIncludesExpiry() {
        when(persistence.publishContext(any()))
                .thenAnswer(invocation -> {
                    PublishUserContextCommand command =
                            invocation.getArgument(0);
                    return Mono.just(new UserContextSnapshot(
                            command.contextId(),
                            command.projectId(),
                            1,
                            command.subjectKeyHash(),
                            command.payload(),
                            command.payloadHash(),
                            command.createdBy(),
                            command.createdAt(),
                            command.expiresAt()
                    ));
                });
        UserContextPayload payload = context();

        service.publishContext(
                PROJECT_ID,
                "a".repeat(64),
                payload,
                NOW.plusSeconds(3_600)
        ).block();
        service.publishContext(
                PROJECT_ID,
                "a".repeat(64),
                payload,
                NOW.plusSeconds(7_200)
        ).block();

        ArgumentCaptor<PublishUserContextCommand> captor =
                ArgumentCaptor.forClass(
                        PublishUserContextCommand.class
                );
        verify(persistence,
                org.mockito.Mockito.times(2))
                .publishContext(captor.capture());
        assertThat(captor.getAllValues())
                .extracting(PublishUserContextCommand::payloadHash)
                .doesNotHaveDuplicates();
    }

    @Test
    void offlinePolicyRejectsActionsOutsidePersistedExperiment() {
        when(persistence.findExperiment(PROJECT_ID, EXPERIMENT_ID))
                .thenReturn(Mono.just(experiment()));
        when(persistence.findAction(PROJECT_ID, ACTION_ID))
                .thenReturn(Mono.just(action()));
        OfflinePolicyEvaluationRequest request =
                new OfflinePolicyEvaluationRequest(
                        EXPERIMENT_ID,
                        OutcomeType.CONVERSION,
                        "invalid-target-v1",
                        List.of(
                                new TargetPolicyWeight(
                                        "UNKNOWN",
                                        new BigDecimal("0.5")
                                ),
                                new TargetPolicyWeight(
                                        "NO_SEND",
                                        new BigDecimal("0.5")
                                )
                        ),
                        new BigDecimal("20")
                );

        assertThatThrownBy(
                () -> service.evaluatePolicy(PROJECT_ID, request).block()
        )
                .isInstanceOf(PushQualityFailure.class)
                .satisfies(error -> {
                    PushQualityFailure response =
                            (PushQualityFailure) error;
                    assertThat(response.kind())
                            .isEqualTo(FailureKind.BAD_REQUEST);
                    assertThat(response.getMessage()).isEqualTo(
                            "TARGET_POLICY_MUST_COVER_EXPERIMENT_ACTIONS"
                    );
                });
        verify(persistence, never()).outcomeSamples(
                any(),
                any(),
                any(),
                any(),
                anyInt()
        );
    }

    @Test
    void decisionCarriesVersionedOperationIdentity() {
        UserContextSnapshot context = contextSnapshot();
        when(persistence.findContext(PROJECT_ID, CONTEXT_ID))
                .thenReturn(Mono.just(context));
        when(persistence.findExperiment(PROJECT_ID, EXPERIMENT_ID))
                .thenReturn(Mono.just(experiment()));
        when(persistence.findActions(eq(PROJECT_ID), any()))
                .thenReturn(Mono.just(Map.of(ACTION_ID, action())));
        when(persistence.findActiveBanditPolicy(PROJECT_ID, EXPERIMENT_ID))
                .thenReturn(Mono.empty());
        when(persistence.saveDecision(any(), eq(3L), anyString()))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        PersonalizationDecision decision = service.decide(
                PROJECT_ID,
                CONTEXT_ID,
                EXPERIMENT_ID,
                "push-op-v1:personalization-decision:g3:"
                        + "50000000-0000-0000-0000-000000000003"
        ).block();

        assertThat(decision).isNotNull();
        ArgumentCaptor<String> fingerprint =
                ArgumentCaptor.forClass(String.class);
        verify(persistence).saveDecision(
                any(),
                eq(3L),
                fingerprint.capture()
        );
        assertThat(fingerprint.getValue()).isEqualTo(
                com.svedentsov.qa.pushquality.domain.PushOperationContracts
                        .framedFingerprint(
                                "push-personalization-decision-v1",
                                PROJECT_ID.toString(),
                                CONTEXT_ID.toString(),
                                EXPERIMENT_ID.toString()
                        )
        );
    }

    @Test
    void sendAndOutcomeCarryVersionedOperationIdentityAndExactTime() {
        when(persistence.recordSendEvent(any())).thenAnswer(invocation -> {
            RecordSendEventCommand command = invocation.getArgument(0);
            return Mono.just(new SendEvent(
                    command.eventId(),
                    command.projectId(),
                    command.decisionId(),
                    command.eventType(),
                    command.providerReferenceHash(),
                    command.occurredAt(),
                    command.recordedAt()
            ));
        });
        when(persistence.recordOutcome(any())).thenAnswer(invocation -> {
            RecordOutcomeCommand command = invocation.getArgument(0);
            return Mono.just(new OutcomeEvent(
                    command.outcomeId(),
                    command.projectId(),
                    command.decisionId(),
                    command.sendEventId(),
                    command.outcomeType(),
                    command.value(),
                    command.occurredAt(),
                    command.recordedAt()
            ));
        });
        Instant occurredAt = NOW.minusSeconds(30);
        UUID sendEventId = UUID.fromString(
                "60000000-0000-0000-0000-000000000001"
        );

        service.recordSendEvent(
                PROJECT_ID,
                DECISION_ID,
                SendEventType.DISPATCHED,
                null,
                "push-op-v1:personalization-send:g4:"
                        + "50000000-0000-0000-0000-000000000004",
                occurredAt
        ).block();
        service.recordOutcome(
                PROJECT_ID,
                DECISION_ID,
                sendEventId,
                OutcomeType.CONVERSION,
                new BigDecimal("1.00"),
                "push-op-v1:personalization-outcome:g5:"
                        + "50000000-0000-0000-0000-000000000005",
                occurredAt
        ).block();

        ArgumentCaptor<RecordSendEventCommand> send =
                ArgumentCaptor.forClass(RecordSendEventCommand.class);
        ArgumentCaptor<RecordOutcomeCommand> outcome =
                ArgumentCaptor.forClass(RecordOutcomeCommand.class);
        verify(persistence).recordSendEvent(send.capture());
        verify(persistence).recordOutcome(outcome.capture());
        assertThat(send.getValue().operationGeneration()).isEqualTo(4L);
        assertThat(send.getValue().requestFingerprint()).isEqualTo(
                com.svedentsov.qa.pushquality.domain.PushOperationContracts
                        .framedFingerprint(
                                "push-personalization-send-v1",
                                PROJECT_ID.toString(),
                                DECISION_ID.toString(),
                                SendEventType.DISPATCHED.name(),
                                "",
                                occurredAt.toString()
                        )
        );
        assertThat(send.getValue().occurredAt()).isEqualTo(occurredAt);
        assertThat(outcome.getValue().operationGeneration()).isEqualTo(5L);
        assertThat(outcome.getValue().requestFingerprint()).isEqualTo(
                com.svedentsov.qa.pushquality.domain.PushOperationContracts
                        .framedFingerprint(
                                "push-personalization-outcome-v1",
                                PROJECT_ID.toString(),
                                DECISION_ID.toString(),
                                sendEventId.toString(),
                                OutcomeType.CONVERSION.name(),
                                "1",
                                occurredAt.toString()
                        )
        );
        assertThat(outcome.getValue().occurredAt()).isEqualTo(occurredAt);
    }

    private static UserContextPayload context() {
        return new UserContextPayload(
                "push-user-context-v1",
                "ru-RU",
                List.of("LOYAL_CUSTOMER"),
                List.of("GROCERY"),
                List.of(),
                List.of("MARKETING_ALLOWED"),
                Map.of(),
                false
        );
    }

    private static UserContextSnapshot contextSnapshot() {
        return new UserContextSnapshot(
                CONTEXT_ID,
                PROJECT_ID,
                1,
                "1".repeat(64),
                context(),
                "2".repeat(64),
                "owner",
                NOW.minusSeconds(60),
                NOW.plusSeconds(3_600)
        );
    }

    private static Experiment experiment() {
        return new Experiment(
                EXPERIMENT_ID,
                PROJECT_ID,
                1,
                new ExperimentPayload(
                        "push-personalization-experiment-v1",
                        "TEST_HOLDOUT",
                        "Test holdout",
                        OutcomeType.CONVERSION,
                        50,
                        NOW.minusSeconds(3_600),
                        NOW.plusSeconds(3_600),
                        List.of(
                                new ExperimentArm(
                                        "TREATMENT",
                                        ACTION_ID,
                                        false,
                                        5_000
                                ),
                                new ExperimentArm(
                                        "HOLDOUT",
                                        null,
                                        true,
                                        5_000
                                )
                        )
                ),
                "b".repeat(64),
                "owner",
                NOW.minusSeconds(7_200)
        );
    }

    private static PersonalizationAction action() {
        return new PersonalizationAction(
                ACTION_ID,
                PROJECT_ID,
                1,
                "action.test",
                UUID.randomUUID(),
                "c".repeat(64),
                new ActionMetadata(
                        "push-personalization-action-v1",
                        "ru-RU",
                        List.of("GROCERY"),
                        List.of("LOYAL_CUSTOMER"),
                        List.of("MARKETING_ALLOWED"),
                        Map.of()
                ),
                "d".repeat(64),
                "owner",
                NOW.minusSeconds(7_200)
        );
    }
}
