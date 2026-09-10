package com.svedentsov.qa.pushquality.dataset.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunExchangeService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetMutationService;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.PushInput;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.EvaluatorVersionSelection;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ExactSingleEvaluatorLaunchRequest;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.GoldenWorkingEvaluation;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.DatasetRevision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ContaminationStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.RunTarget;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.RunStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.TestRun;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.TestRunItem;
import com.svedentsov.qa.pushquality.domain.PushScoreExplanationContracts.SemanticExchange;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.UUID;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushDatasetTestRunControllerTest {

    @Test
    void freezesAndListsOnlyTheCanonicalReadyTestRevisionCollection() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        DatasetRevision revision = new DatasetRevision(
            revisionId, projectId, datasetId, 1, 7,
            DatasetPurpose.CALIBRATION, 1, "a".repeat(64), null, null,
            ContaminationStatus.UNKNOWN, null, "actor", Instant.EPOCH
        );
        PushDatasetTestRunService service = mock(PushDatasetTestRunService.class);
        PushDatasetTestRunExchangeService exchanges =
            mock(PushDatasetTestRunExchangeService.class);
        PushDatasetMutationService mutations =
            mock(PushDatasetMutationService.class);
        when(mutations.createReadyManifestRevision(
            projectId, datasetId, "freeze-key", "\"push-dataset-7\""
        )).thenReturn(Mono.just(revision));
        when(service.listRevisions(projectId, datasetId))
            .thenReturn(Flux.just(revision));
        PushDatasetTestRunController controller =
            new PushDatasetTestRunController(service, exchanges, mutations);

        StepVerifier.create(controller.freezeReadyRevision(
                projectId, datasetId, "\"push-dataset-7\"", "freeze-key"
            ))
            .assertNext(response -> {
                assertThat(response.getStatusCode().value()).isEqualTo(201);
                assertThat(response.getHeaders().getLocation()).hasToString(
                    "/api/v1/projects/%s/push-quality/datasets/%s/revisions/%s"
                        .formatted(projectId, datasetId, revisionId)
                );
                assertThat(response.getHeaders().getETag())
                    .isEqualTo("\"push-dataset-7\"");
                assertThat(response.getBody()).isEqualTo(revision);
            })
            .verifyComplete();

        StepVerifier.create(controller.listTestRevisions(projectId, datasetId))
            .expectNext(revision)
            .verifyComplete();
    }

    @Test
    void launchesGoldenWorkingEvaluationWithoutCallerSelectedBinding() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID programId = UUID.randomUUID();
        UUID publicationId = UUID.randomUUID();
        UUID evaluatorVersionId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        Instant now = Instant.parse("2026-09-14T05:15:00Z");
        DatasetRevision revision = new DatasetRevision(
            revisionId, projectId, datasetId, 4, 9,
            DatasetPurpose.CALIBRATION, 600, "a".repeat(64), null, null,
            ContaminationStatus.UNKNOWN, null, "curator", now
        );
        TestRun run = new TestRun(
            runId, projectId, datasetId, revisionId,
            null, null, null, publicationId, UUID.randomUUID(), 3,
            "b".repeat(64), java.util.List.of(),
            DatasetPurpose.CALIBRATION, RunStatus.PREPARING,
            1, 1, 600, 0, 0, null, null,
            now, null, now, null, RunTarget.EVALUATOR_VERSION
        );
        GoldenWorkingEvaluation receipt = new GoldenWorkingEvaluation(
            programId, "TOV_LETTER_YO", evaluatorVersionId,
            publicationId, revision, run
        );
        PushDatasetTestRunService service = mock(PushDatasetTestRunService.class);
        PushDatasetTestRunExchangeService exchanges =
            mock(PushDatasetTestRunExchangeService.class);
        when(service.launchGoldenWorkingEvaluation(
            projectId, datasetId, "\"push-dataset-9\"", "working-key"
        )).thenReturn(Mono.just(receipt));

        StepVerifier.create(new PushDatasetTestRunController(
                service, exchanges, mock(PushDatasetMutationService.class)
            )
                .launchGoldenWorkingEvaluation(
                    projectId, datasetId, "\"push-dataset-9\"", "working-key"
                ))
            .assertNext(response -> {
                assertThat(response.getStatusCode().value()).isEqualTo(202);
                assertThat(response.getHeaders().getLocation()).hasToString(
                    "/api/v1/projects/%s/push-quality/dataset-test-runs/%s"
                        .formatted(projectId, runId)
                );
                assertThat(response.getBody()).isEqualTo(receipt);
            })
            .verifyComplete();
    }

    @Test
    void launchesExactSingleEvaluatorThroughAuthenticatedServiceBoundary() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID publicationId = UUID.randomUUID();
        UUID evaluatorVersionId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        ExactSingleEvaluatorLaunchRequest request =
            new ExactSingleEvaluatorLaunchRequest(
                revisionId,
                publicationId,
                new EvaluatorVersionSelection("CONTROL_EVALUATOR", evaluatorVersionId)
            );
        Instant now = Instant.parse("2026-09-06T10:00:00Z");
        TestRun run = new TestRun(
            runId, projectId, datasetId, revisionId,
            null, null, null, publicationId, UUID.randomUUID(), 83,
            "a".repeat(64), java.util.List.of(), DatasetPurpose.HELD_OUT, RunStatus.PREPARING,
            1, 1, 120, 0, 0, null, null, now, null, now, null,
            RunTarget.EVALUATOR_VERSION
        );
        PushDatasetTestRunService service = mock(PushDatasetTestRunService.class);
        PushDatasetTestRunExchangeService exchanges =
            mock(PushDatasetTestRunExchangeService.class);
        when(service.launchExactSingleEvaluator(
            projectId, datasetId, "independent-control-run", request
        )).thenReturn(Mono.just(run));

        StepVerifier.create(new PushDatasetTestRunController(
                service, exchanges, mock(PushDatasetMutationService.class)
            )
                .launchExactSingleEvaluator(
                    projectId, datasetId, "independent-control-run", request
                ))
            .assertNext(response -> {
                assertThat(response.getStatusCode().value()).isEqualTo(202);
                assertThat(response.getHeaders().getLocation()).hasToString(
                    "/api/v1/projects/%s/push-quality/dataset-test-runs/%s"
                        .formatted(projectId, runId)
                );
                assertThat(response.getBody()).isEqualTo(run);
            })
            .verifyComplete();
    }

    @Test
    void projectsRunItemInputWithoutInternalContextFields() {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        PushDatasetTestRunService service = mock(PushDatasetTestRunService.class);
        PushDatasetTestRunExchangeService exchanges =
            mock(PushDatasetTestRunExchangeService.class);
        TestRunItem item = new TestRunItem(
            itemId, UUID.randomUUID(), 1, "Public item",
            new PushInput(
                "Title", "Body", "ru-RU", "IOS", "SERVICE", "user-42",
                "Insight", "Details", "group-42", UUID.randomUUID(),
                "artifact-42", "campaign-context"
            ),
            com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ItemStatus.COMPLETED,
            Map.of(), Map.of(), null, false, Instant.parse("2026-09-14T05:15:00Z"),
            Instant.parse("2026-09-14T05:15:01Z")
        );
        when(service.listRunItems(projectId, runId)).thenReturn(Flux.just(item));

        StepVerifier.create(new PushDatasetTestRunController(
                service, exchanges, mock(PushDatasetMutationService.class)
            )
                .listRunItems(projectId, runId))
            .assertNext(response -> {
                JsonNode input = new ObjectMapper().findAndRegisterModules()
                    .valueToTree(response).path("input");
                assertThat(input.fieldNames()).toIterable().containsExactlyInAnyOrder(
                    "title", "body", "insightTitle", "insightDescription"
                );
                assertThat(input.has("id")).isFalse();
                assertThat(input.has("subjectGroupKey")).isFalse();
                assertThat(input.has("locale")).isFalse();
                assertThat(input.has("platform")).isFalse();
                assertThat(input.has("campaignType")).isFalse();
                assertThat(input.has("campaignContext")).isFalse();
            })
            .verifyComplete();
    }

    @Test
    void returnsTheExactGoldenEvaluatorExchangeContract() {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        String evaluatorCode = "TOV_POSITIONING_CLAIM";
        SemanticExchange exchange = mock(SemanticExchange.class);
        PushDatasetTestRunService service = mock(PushDatasetTestRunService.class);
        PushDatasetTestRunExchangeService exchanges =
            mock(PushDatasetTestRunExchangeService.class);
        when(exchanges.exchange(projectId, runId, itemId, evaluatorCode))
            .thenReturn(Mono.just(exchange));

        StepVerifier.create(new PushDatasetTestRunController(
                service, exchanges, mock(PushDatasetMutationService.class)
            )
                .exchange(projectId, runId, itemId, evaluatorCode))
            .assertNext(response -> {
                assertThat(response.getStatusCode().value()).isEqualTo(200);
                assertThat(response.getBody()).isSameAs(exchange);
                assertThat(response.getHeaders().getCacheControl())
                    .isEqualTo("no-store");
            })
            .verifyComplete();
    }
}
