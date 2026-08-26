package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort.FrozenRun;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort.QualityExample;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort.CreateItemCommand;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.CreateItemRequest;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.CreateDatasetRequest;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Dataset;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetItem;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Decision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.ItemLifecycle;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Oracle;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.PushInput;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.CalculateQualityRequest;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.Prediction;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PushDatasetServiceTest {

    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID DATASET_ID = UUID.randomUUID();
    private static final UUID ITEM_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-08-16T09:00:00Z");
    private PushProjectScopeAuthorizer projects;
    private PermissionDecisionService permissions;
    private PushDatasetPort port;
    private PushDatasetService service;

    @BeforeEach
    void setUp() {
        projects = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        port = mock(PushDatasetPort.class);
        when(projects.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(
            RequestIdentity.authenticated("owner", "owner-id", List.of(), List.of(),
                List.of(PROJECT_ID.toString()), List.of())
        ));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        service = new PushDatasetService(
            projects, permissions, port, new PushDatasetQualityCalculator(),
            Clock.fixed(NOW, ZoneOffset.UTC), new ObjectMapper().findAndRegisterModules()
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
    void keepsOptionalDatasetEnrichmentVisibleWithoutMasking() {
        PushInput input = new PushInput(
            "Скидка на кофе",
            "Только сегодня",
            "ru-RU",
            "ANDROID",
            "PROMO",
            "customer-42",
            "Интерес к кофе",
            "Покупал кофе дважды за месяц",
            "coffee-cohort"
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
                assertThat(item.input().id()).isEqualTo("customer-42");
                assertThat(item.input().insightTitle())
                    .isEqualTo("Интерес к кофе");
                assertThat(item.input().insightDescription())
                    .isEqualTo("Покупал кофе дважды за месяц");
            })
            .verifyComplete();

        ArgumentCaptor<CreateItemCommand> command =
            ArgumentCaptor.forClass(CreateItemCommand.class);
        verify(port).createItem(command.capture());
        assertThat(command.getValue().input()).isEqualTo(input);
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
