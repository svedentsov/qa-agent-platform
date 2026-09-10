package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort.CreateItemCommand;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort.FrozenRun;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort.QualityExample;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.CalculateQualityRequest;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.Prediction;
import com.svedentsov.qa.shared.exception.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PushDatasetServiceTest {

    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID DATASET_ID = UUID.randomUUID();
    private static final UUID ITEM_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-08-16T09:00:00Z");
    private static final TransactionalOperator PASSTHROUGH = new TransactionalOperator() {
        @Override
        public <T> Flux<T> execute(org.springframework.transaction.reactive.TransactionCallback<T> action) {
            return Flux.from(action.doInTransaction(null));
        }
    };
    private PushProjectScopeAuthorizer projects;
    private PermissionDecisionService permissions;
    private PushDatasetPort port;
    private PushDatasetAuditPort audit;
    private PushDatasetService service;

    @BeforeEach
    void setUp() {
        projects = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        port = mock(PushDatasetPort.class);
        audit = mock(PushDatasetAuditPort.class);
        when(projects.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(
            new PushActor("owner-id", Optional.of("owner"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(audit.write(any())).thenReturn(Mono.empty());
        service = new PushDatasetService(
            projects, permissions, port, audit, new PushDatasetQualityCalculator(),
            Clock.fixed(NOW, ZoneOffset.UTC), new ObjectMapper().findAndRegisterModules(), PASSTHROUGH
        );
    }

    @Test
    void freezesPredictionsBeforeLoadingOracleAndCompletingMetrics() {
        when(port.findDataset(PROJECT_ID, DATASET_ID)).thenReturn(Mono.just(dataset(DatasetPurpose.REGRESSION)));
        when(port.freezeQualityRun(any())).thenAnswer(invocation -> {
            PushDatasetPort.FreezeQualityRunCommand command = invocation.getArgument(0);
            return Mono.just(new FrozenRun(
                command.runId(), DATASET_ID, 4, DatasetPurpose.REGRESSION, NOW
            ));
        });
        when(port.loadQualityExamples(PROJECT_ID, DATASET_ID, "PII_LEAK"))
            .thenReturn(Flux.just(new QualityExample(
                ITEM_ID, Decision.BLOCK, 0.8, 1.0, List.of("PII")
            )));
        when(port.completeQualityRun(any(), any(), eq(NOW))).thenReturn(Mono.empty());

        StepVerifier.create(service.calculateQuality(
                PROJECT_ID,
                DATASET_ID,
                new CalculateQualityRequest(
                    "PII_LEAK", "v1",
                    List.of(new Prediction(ITEM_ID, Decision.BLOCK, 0.9, List.of("PII")))
                )
            ))
            .assertNext(run -> {
                assertThat(run.datasetRevision()).isEqualTo(4);
                assertThat(run.metrics().truePositive()).isEqualTo(1);
                assertThat(run.predictionsSha256()).hasSize(64);
            })
            .verifyComplete();

        InOrder order = inOrder(port);
        order.verify(port).freezeQualityRun(any());
        order.verify(port).loadQualityExamples(PROJECT_ID, DATASET_ID, "PII_LEAK");
        order.verify(port).completeQualityRun(any(), any(), eq(NOW));
    }

    @Test
    void usesSeparateDatasetCapabilitiesForReadCreateEditAndRun() {
        when(port.listDatasets(PROJECT_ID)).thenReturn(Flux.empty());
        StepVerifier.create(service.list(PROJECT_ID)).verifyComplete();
        verify(permissions).require(PUSH_QUALITY_DATASET_READ);

        reset(permissions);
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(port.createDataset(any())).thenReturn(Mono.just(dataset(DatasetPurpose.REGRESSION)));
        StepVerifier.create(service.create(
                PROJECT_ID,
                new CreateDatasetRequest("Dataset", "", DatasetPurpose.REGRESSION)
            ))
            .expectNextCount(1)
            .verifyComplete();
        verify(permissions).require(PUSH_QUALITY_DATASET_CREATE);

        reset(permissions);
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(port.findDataset(PROJECT_ID, DATASET_ID))
            .thenReturn(Mono.just(dataset(DatasetPurpose.REGRESSION)));
        when(port.updateDataset(any())).thenReturn(Mono.just(dataset(DatasetPurpose.REGRESSION)));
        StepVerifier.create(service.update(
                PROJECT_ID,
                DATASET_ID,
                "\"push-dataset-4\"",
                new com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.UpdateDatasetRequest(
                    "Renamed", null, null
                )
            ))
            .expectNextCount(1)
            .verifyComplete();
        verify(permissions).require(PUSH_QUALITY_DATASET_EDIT);

        reset(permissions);
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(port.findDataset(PROJECT_ID, DATASET_ID))
            .thenReturn(Mono.just(dataset(DatasetPurpose.HELD_OUT)));
        StepVerifier.create(service.calculateQuality(
                PROJECT_ID,
                DATASET_ID,
                new CalculateQualityRequest(
                    "PII_LEAK", "v1",
                    List.of(new Prediction(ITEM_ID, Decision.PASS, null, List.of()))
                )
            ))
            .expectError(PushQualityFailure.class)
            .verify();
        verify(permissions).require(PUSH_QUALITY_DATASET_RUN);

        verify(permissions, never()).require("PUSH_QUALITY_PROFILE_READ");
        verify(permissions, never()).require("PUSH_QUALITY_PROFILE_EDIT");
    }

    @Test
    void writesContentMinimizedDatasetAuditOnlyAfterTheMutationSucceeds() {
        Dataset persisted = dataset(DatasetPurpose.REGRESSION);
        when(port.createDataset(any())).thenReturn(Mono.just(persisted));

        StepVerifier.create(service.create(
                PROJECT_ID,
                new CreateDatasetRequest("Dataset", "", DatasetPurpose.REGRESSION)
            ))
            .expectNext(persisted)
            .verifyComplete();

        ArgumentCaptor<PushDatasetAuditPort.Mutation> mutation = ArgumentCaptor.forClass(
            PushDatasetAuditPort.Mutation.class
        );
        InOrder order = inOrder(port, audit);
        order.verify(port).createDataset(any());
        order.verify(audit).write(mutation.capture());
        assertThat(mutation.getValue()).isEqualTo(new PushDatasetAuditPort.DatasetMutation(
            PROJECT_ID, DATASET_ID, DatasetPurpose.REGRESSION, DatasetStatus.ACTIVE,
            4, PushDatasetAuditPort.Operation.CREATED, NOW
        ));
    }

    @Test
    void refusesClientSuppliedPredictionsForHeldOutDataset() {
        when(port.findDataset(PROJECT_ID, DATASET_ID)).thenReturn(Mono.just(dataset(DatasetPurpose.HELD_OUT)));

        StepVerifier.create(service.calculateQuality(
                PROJECT_ID,
                DATASET_ID,
                new CalculateQualityRequest(
                    "PII_LEAK", "v1",
                    List.of(new Prediction(ITEM_ID, Decision.BLOCK, null, List.of()))
                )
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(error.getMessage())
                    .isEqualTo("PUSH_DATASET_HELD_OUT_REQUIRES_TRUSTED_EXECUTION");
            })
            .verify();

        verify(port, never()).freezeQualityRun(any());
        verify(port, never()).loadQualityExamples(any(), any(), any());
    }

    @Test
    void marksFrozenRunFailedWhenPredictionSetDoesNotMatchOracleExamples() {
        UUID secondItem = UUID.randomUUID();
        when(port.findDataset(PROJECT_ID, DATASET_ID)).thenReturn(Mono.just(dataset(DatasetPurpose.REGRESSION)));
        when(port.freezeQualityRun(any())).thenAnswer(invocation -> {
            PushDatasetPort.FreezeQualityRunCommand command = invocation.getArgument(0);
            return Mono.just(new FrozenRun(
                command.runId(), DATASET_ID, 4, DatasetPurpose.REGRESSION, NOW
            ));
        });
        when(port.loadQualityExamples(PROJECT_ID, DATASET_ID, "PII_LEAK"))
            .thenReturn(Flux.just(
                new QualityExample(ITEM_ID, Decision.BLOCK, null, null, List.of()),
                new QualityExample(secondItem, Decision.PASS, null, null, List.of())
            ));
        when(port.failQualityRun(any(), eq("PUSH_DATASET_PREDICTIONS_MUST_MATCH_LABELED_ITEMS"), eq(NOW)))
            .thenReturn(Mono.empty());

        StepVerifier.create(service.calculateQuality(
                PROJECT_ID,
                DATASET_ID,
                new CalculateQualityRequest(
                    "PII_LEAK", "v1",
                    List.of(new Prediction(ITEM_ID, Decision.BLOCK, null, List.of()))
                )
            ))
            .expectErrorSatisfies(error -> assertThat(error.getMessage())
                .isEqualTo("PUSH_DATASET_PREDICTIONS_MUST_MATCH_LABELED_ITEMS"))
            .verify();

        verify(port).failQualityRun(
            any(),
            eq("PUSH_DATASET_PREDICTIONS_MUST_MATCH_LABELED_ITEMS"),
            eq(NOW)
        );
    }

    @Test
    void keepsDatasetContentVisibleWithoutClientContextFields() {
        DatasetInput input = new DatasetInput(
            "Скидка на кофе",
            "Только сегодня",
            "Интерес к кофе",
            "Покупал кофе дважды за месяц"
        );
        Oracle oracle = new Oracle(Decision.PASS, java.util.Map.of());
        when(port.findDataset(PROJECT_ID, DATASET_ID))
            .thenReturn(Mono.just(dataset(DatasetPurpose.REGRESSION)));
        when(port.createItem(any())).thenAnswer(invocation -> {
            CreateItemCommand command = invocation.getArgument(0);
            return Mono.just(new DatasetItem(
                command.id(), command.projectId(), command.datasetId(),
                command.name(), command.input(), command.oracle(), true,
                command.labelStatus(), ItemLifecycle.ACTIVE, 1,
                command.now(), command.now()
            ));
        });

        StepVerifier.create(service.createItem(
                PROJECT_ID,
                DATASET_ID,
                new CreateItemRequest(
                    "Coffee",
                    input,
                    oracle,
                    LabelStatus.REVIEWED
                )
            ))
            .assertNext(item -> {
                assertThat(item.input().title()).isEqualTo(input.title());
                assertThat(item.input().body()).isEqualTo(input.body());
                assertThat(item.input().insightTitle())
                    .isEqualTo("Интерес к кофе");
                assertThat(item.input().insightDescription())
                    .isEqualTo("Покупал кофе дважды за месяц");
                assertThat(item.input().locale()).isEqualTo("ru-RU");
                assertThat(item.input().platform()).isEqualTo("PUSH");
                assertThat(item.input().campaignType()).isEqualTo("PROMO");
                assertThat(item.input().id()).isNull();
                assertThat(item.input().subjectGroupKey()).isNull();
            })
            .verifyComplete();

        ArgumentCaptor<CreateItemCommand> command =
            ArgumentCaptor.forClass(CreateItemCommand.class);
        verify(port).createItem(command.capture());
        assertThat(command.getValue().input().title()).isEqualTo(input.title());
        assertThat(command.getValue().input().body()).isEqualTo(input.body());
        assertThat(command.getValue().input().insightTitle()).isEqualTo(input.insightTitle());
        assertThat(command.getValue().input().insightDescription()).isEqualTo(input.insightDescription());
    }

    @Test
    void refusesMoreThanOneEvaluatorExpectationPerDatasetItem() {
        when(port.findDataset(PROJECT_ID, DATASET_ID))
            .thenReturn(Mono.just(dataset(DatasetPurpose.REGRESSION)));
        DatasetInput input = new DatasetInput(
            "Проверка одной проверки",
            "Текст push-сообщения",
            null,
            null
        );
        Oracle oracle = new Oracle(
            Decision.PASS,
            java.util.Map.of(
                "CHECK_A", new com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.EvaluatorExpectation(
                    Decision.PASS, null, null, List.of()
                ),
                "CHECK_B", new com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.EvaluatorExpectation(
                    Decision.BLOCK, null, null, List.of()
                )
            )
        );

        assertThatThrownBy(() -> service.createItem(
            PROJECT_ID,
            DATASET_ID,
            new CreateItemRequest("Single evaluator item", input, oracle, LabelStatus.LABELED)
        ))
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_DATASET_EXPECTATION_CARDINALITY_INVALID");

        verify(port, never()).createItem(any());
    }

    @Test
    void projectScopeRejectionHidesKnownDatasetAndOracleBeforeAnyPortRead() {
        UUID foreignProjectId = UUID.randomUUID();
        when(projects.requireProjectAccess(foreignProjectId)).thenReturn(
            Mono.error(new NotFoundException("Project not found"))
        );

        StepVerifier.create(service.getItem(
                foreignProjectId,
                DATASET_ID,
                ITEM_ID
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(NotFoundException.class);
                assertThat(error.getMessage()).isEqualTo("Project not found");
            })
            .verify();

        verify(port, never()).findDataset(
            foreignProjectId,
            DATASET_ID
        );
        verify(port, never()).findItem(
            foreignProjectId,
            DATASET_ID,
            ITEM_ID
        );
        verify(permissions, never()).require(PUSH_QUALITY_DATASET_READ);
    }

    @Test
    void enforcesApprovedOracleEvaluatorScoreAndFindingCodeSemantics() {
        DatasetInput input = new DatasetInput("t", "b", null, null);

        assertThatThrownBy(() -> service.createItem(
            PROJECT_ID,
            DATASET_ID,
            new CreateItemRequest(
                "Item",
                input,
                new Oracle(Decision.PASS, Map.of(
                    "not_stable", new EvaluatorExpectation(
                        Decision.PASS, null, null, List.of()
                    )
                )),
                LabelStatus.LABELED
            )
        ))
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_DATASET_EVALUATOR_CODE_INVALID");

        assertThatThrownBy(() -> service.createItem(
            PROJECT_ID,
            DATASET_ID,
            new CreateItemRequest(
                "Item",
                input,
                new Oracle(Decision.PASS, Map.of(
                    "STABLE_CODE", new EvaluatorExpectation(
                        Decision.PASS, 0.9, 0.1, List.of()
                    )
                )),
                LabelStatus.LABELED
            )
        ))
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_DATASET_EXPECTED_SCORE_INVALID");

        assertThatThrownBy(() -> service.createItem(
            PROJECT_ID,
            DATASET_ID,
            new CreateItemRequest(
                "Item",
                input,
                new Oracle(Decision.PASS, Map.of(
                    "STABLE_CODE", new EvaluatorExpectation(
                        Decision.PASS, null, null, List.of("not_stable")
                    )
                )),
                LabelStatus.LABELED
            )
        ))
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_DATASET_EXPECTED_FINDING_CODE_INVALID");
    }

    @Test
    void keepsItemNameWithinTheDatabaseContractWhilePayloadTextUsesTheLargerLimit() {
        DatasetInput input = new DatasetInput(
            "t".repeat(32_768), "b".repeat(32_768), null, null
        );
        Oracle oracle = new Oracle(Decision.PASS, java.util.Map.of());

        assertThatThrownBy(() -> service.createItem(
            PROJECT_ID,
            DATASET_ID,
            new CreateItemRequest("n".repeat(161), input, oracle, LabelStatus.LABELED)
        ))
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_DATASET_ITEM_NAME_INVALID");
        verify(port, never()).createItem(any());
    }

    @Test
    void keepsServerOwnedScreeningDatasetsOutOfThePublicBoundary() {
        Dataset publicDataset = dataset(DatasetPurpose.REGRESSION);
        Dataset screening = dataset(DatasetPurpose.SCREENING);
        when(port.listDatasets(PROJECT_ID)).thenReturn(Flux.just(
            screening, publicDataset
        ));

        StepVerifier.create(service.list(PROJECT_ID))
            .expectNext(publicDataset)
            .verifyComplete();

        assertThatThrownBy(() -> service.create(
            PROJECT_ID,
            new CreateDatasetRequest(
                "Client screening", "must be rejected",
                DatasetPurpose.SCREENING
            )
        ))
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_DATASET_SCREENING_IS_SERVER_OWNED");

        verify(port, never()).createDataset(any());
    }

    private Dataset dataset(DatasetPurpose purpose) {
        return new Dataset(
            DATASET_ID, PROJECT_ID, "Dataset", "", purpose,
            DatasetStatus.ACTIVE, 4, 1, 1, NOW, NOW
        );
    }
}
