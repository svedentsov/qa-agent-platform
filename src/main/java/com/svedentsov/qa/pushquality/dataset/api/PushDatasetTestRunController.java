package com.svedentsov.qa.pushquality.dataset.api;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunService;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.*;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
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

    public PushDatasetTestRunController(PushDatasetTestRunService service) {
        this.service = service;
    }

    @PostMapping("/datasets/{datasetId}/revisions")
    public Mono<ResponseEntity<DatasetRevision>> createRevision(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestHeader(HttpHeaders.IF_MATCH) String ifMatch
    ) {
        return service.createRevision(projectId, datasetId, ifMatch)
            .map(revision -> ResponseEntity.status(HttpStatus.CREATED)
                .location(URI.create(
                    "/api/v1/projects/%s/push-quality/datasets/%s/revisions/%s"
                        .formatted(projectId, datasetId, revision.id())
                ))
                .body(revision));
    }

    @GetMapping("/datasets/{datasetId}/revisions")
    public Flux<DatasetRevision> listRevisions(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId
    ) {
        return service.listRevisions(projectId, datasetId);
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
    public Flux<TestRunItem> listRunItems(
        @PathVariable UUID projectId,
        @PathVariable UUID runId
    ) {
        return service.listRunItems(projectId, runId);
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

    private static String runEtag(long revision) {
        return "\"push-dataset-test-run-%d\"".formatted(revision);
    }

    private static String suiteEtag(long revision) {
        return "\"push-dataset-test-suite-%d\"".formatted(revision);
    }
}
