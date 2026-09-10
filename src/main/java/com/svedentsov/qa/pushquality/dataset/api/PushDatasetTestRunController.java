package com.svedentsov.qa.pushquality.dataset.api;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunExchangeService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetMutationService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetEtag;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetInput;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.PushInput;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.*;
import com.svedentsov.qa.pushquality.domain.PushScoreExplanationContracts.SemanticExchange;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-quality")
public final class PushDatasetTestRunController {

    private final PushDatasetTestRunService service;
    private final PushDatasetTestRunExchangeService exchanges;
    private final PushDatasetMutationService mutations;

    public PushDatasetTestRunController(
        PushDatasetTestRunService service,
        PushDatasetTestRunExchangeService exchanges,
        PushDatasetMutationService mutations
    ) {
        this.service = service;
        this.exchanges = exchanges;
        this.mutations = mutations;
    }

    @GetMapping("/datasets/{datasetId}/test-revisions")
    public Flux<DatasetRevision> listTestRevisions(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId
    ) {
        return service.listRevisions(projectId, datasetId);
    }

    @PostMapping("/datasets/{datasetId}/test-revisions")
    public Mono<ResponseEntity<DatasetRevision>> freezeReadyRevision(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey
    ) {
        return mutations.createReadyManifestRevision(
                projectId, datasetId, idempotencyKey, ifMatch
            )
            .map(revision -> ResponseEntity.status(HttpStatus.CREATED)
                .location(revisionLocation(
                    projectId, datasetId, revision.id()
                ))
                .eTag(PushDatasetEtag.forRevision(revision.datasetRevision()))
                .body(revision));
    }

    @GetMapping("/datasets/{datasetId}/revisions/{revisionId}")
    public Mono<DatasetRevision> getRevision(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID revisionId
    ) {
        return service.getRevision(projectId, datasetId, revisionId);
    }

    @PostMapping(
        "/datasets/{datasetId}/revisions/{revisionId}/contamination-attestations"
    )
    public Mono<DatasetRevision> attestContamination(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID revisionId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestBody ContaminationAttestationRequest request
    ) {
        return service.attestContamination(
            projectId, datasetId, revisionId, idempotencyKey, request
        );
    }

    @PostMapping("/datasets/{datasetId}/test-runs")
    public Mono<ResponseEntity<TestRun>> launch(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestBody LaunchRunRequest request
    ) {
        return service.launch(projectId, datasetId, idempotencyKey, request)
            .map(run -> ResponseEntity.status(HttpStatus.ACCEPTED)
                .location(runLocation(projectId, run.id()))
                .eTag(runEtag(run.revision()))
                .body(run));
    }

    @PostMapping("/datasets/{datasetId}/test-runs:exact-single-evaluator")
    public Mono<ResponseEntity<TestRun>> launchExactSingleEvaluator(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestBody ExactSingleEvaluatorLaunchRequest request
    ) {
        return service.launchExactSingleEvaluator(
                projectId, datasetId, idempotencyKey, request
            )
            .map(run -> ResponseEntity.status(HttpStatus.ACCEPTED)
                .location(runLocation(projectId, run.id()))
                .eTag(runEtag(run.revision()))
                .body(run));
    }

    @PostMapping("/datasets/{datasetId}/golden-working-evaluations")
    public Mono<ResponseEntity<GoldenWorkingEvaluation>>
    launchGoldenWorkingEvaluation(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey
    ) {
        return service.launchGoldenWorkingEvaluation(
                projectId, datasetId, ifMatch, idempotencyKey
            )
            .map(receipt -> ResponseEntity.status(HttpStatus.ACCEPTED)
                .location(runLocation(projectId, receipt.testRun().id()))
                .eTag(runEtag(receipt.testRun().revision()))
                .body(receipt));
    }

    @PostMapping("/datasets/{datasetId}/test-runs:exact-single-evaluator:resumable")
    public Mono<ResponseEntity<TestRun>> launchIndependentControlExactSingleEvaluator(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestBody ExactSingleEvaluatorLaunchRequest request
    ) {
        return service.launchIndependentControlExactSingleEvaluator(
                projectId, datasetId, idempotencyKey, request
            )
            .map(run -> ResponseEntity.status(HttpStatus.ACCEPTED)
                .location(runLocation(projectId, run.id()))
                .eTag(runEtag(run.revision()))
                .body(run));
    }

    @GetMapping("/datasets/{datasetId}/test-runs")
    public Flux<TestRun> listRuns(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId
    ) {
        return service.listRuns(projectId, datasetId);
    }

    @GetMapping("/dataset-test-runs/{runId}")
    public Mono<ResponseEntity<TestRun>> getRun(
        @PathVariable UUID projectId,
        @PathVariable UUID runId
    ) {
        return service.getRun(projectId, runId)
            .map(run -> ResponseEntity.ok()
                .eTag(runEtag(run.revision())).body(run));
    }

    @GetMapping("/dataset-test-runs/{runId}/items")
    public Flux<TestRunItemResponse> listRunItems(
        @PathVariable UUID projectId,
        @PathVariable UUID runId
    ) {
        return service.listRunItems(projectId, runId)
            .map(PushDatasetTestRunController::itemResponseBody);
    }

    @GetMapping(
        value = "/dataset-test-runs/{runId}/items/{itemId}"
            + "/evaluators/{evaluatorCode}/exchange",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<SemanticExchange>> exchange(
        @PathVariable UUID projectId,
        @PathVariable UUID runId,
        @PathVariable UUID itemId,
        @PathVariable String evaluatorCode
    ) {
        return exchanges.exchange(projectId, runId, itemId, evaluatorCode)
            .map(body -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(body));
    }

    @PostMapping("/dataset-test-runs/{runId}/retry")
    public Mono<ResponseEntity<TestRun>> retry(
        @PathVariable UUID projectId,
        @PathVariable UUID runId,
        @RequestHeader("Idempotency-Key") String idempotencyKey
    ) {
        return service.retry(projectId, runId, idempotencyKey)
            .map(run -> ResponseEntity.status(HttpStatus.ACCEPTED)
                .location(runLocation(projectId, run.id()))
                .eTag(runEtag(run.revision()))
                .body(run));
    }

    @PostMapping("/dataset-test-suites")
    public Mono<ResponseEntity<TestSuite>> launchSuite(
        @PathVariable UUID projectId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestBody LaunchSuiteRequest request
    ) {
        return service.launchSuite(projectId, idempotencyKey, request)
            .map(suite -> ResponseEntity.status(HttpStatus.ACCEPTED)
                .location(URI.create(
                    "/api/v1/projects/%s/push-quality/dataset-test-suites/%s"
                        .formatted(projectId, suite.id())
                ))
                .eTag(suiteEtag(suite.revision()))
                .body(suite));
    }

    @GetMapping("/dataset-test-suites/{suiteId}")
    public Mono<ResponseEntity<TestSuite>> getSuite(
        @PathVariable UUID projectId,
        @PathVariable UUID suiteId
    ) {
        return service.getSuite(projectId, suiteId)
            .map(suite -> ResponseEntity.ok()
                .eTag(suiteEtag(suite.revision())).body(suite));
    }

    private static URI runLocation(UUID projectId, UUID runId) {
        return URI.create(
            "/api/v1/projects/%s/push-quality/dataset-test-runs/%s"
                .formatted(projectId, runId)
        );
    }

    private static URI revisionLocation(
        UUID projectId, UUID datasetId, UUID revisionId
    ) {
        return URI.create(
            "/api/v1/projects/%s/push-quality/datasets/%s/revisions/%s"
                .formatted(projectId, datasetId, revisionId)
        );
    }

    private static String runEtag(long revision) {
        return "\"push-dataset-test-run-%d\"".formatted(revision);
    }

    private static String suiteEtag(long revision) {
        return "\"push-dataset-test-suite-%d\"".formatted(revision);
    }

    static TestRunItemResponse itemResponseBody(TestRunItem item) {
        PushInput input = item.input();
        DatasetInput publicInput = input == null ? null : new DatasetInput(
            input.title(), input.body(), input.insightTitle(), input.insightDescription()
        );
        return new TestRunItemResponse(
            item.itemId(), item.operationalRowId(), item.ordinal(), item.name(), publicInput,
            item.status(), item.predictions(), item.quality(), item.errorCode(),
            item.detailsRedacted(), item.startedAt(), item.completedAt()
        );
    }
}
