package com.svedentsov.qa.pushquality.dataset.api;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetService;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.CalculateQualityRequest;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.QualityRun;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-quality/datasets")
public final class PushDatasetController {

    private final PushDatasetService service;

    public PushDatasetController(PushDatasetService service) {
        this.service = service;
    }

    @GetMapping
    public Flux<Dataset> list(@PathVariable UUID projectId) {
        return service.list(projectId);
    }

    @GetMapping("/{datasetId}")
    public Mono<ResponseEntity<Dataset>> get(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId
    ) {
        return service.get(projectId, datasetId).map(PushDatasetController::datasetResponse);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<ResponseEntity<Dataset>> create(
        @PathVariable UUID projectId,
        @RequestBody CreateDatasetRequest request
    ) {
        return service.create(projectId, request).map(dataset -> ResponseEntity
            .created(URI.create("/api/v1/projects/%s/push-quality/datasets/%s".formatted(projectId, dataset.id())))
            .eTag(datasetEtag(dataset.revision()))
            .body(dataset));
    }

    @PatchMapping("/{datasetId}")
    public Mono<ResponseEntity<Dataset>> update(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
        @RequestBody UpdateDatasetRequest request
    ) {
        return service.update(projectId, datasetId, ifMatch, request)
            .map(PushDatasetController::datasetResponse);
    }

    @DeleteMapping("/{datasetId}")
    public Mono<ResponseEntity<Void>> archive(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch
    ) {
        return service.archiveDataset(projectId, datasetId, ifMatch)
            .thenReturn(ResponseEntity.noContent().build());
    }

    @GetMapping("/{datasetId}/items")
    public Flux<DatasetItem> listItems(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId
    ) {
        return service.listItems(projectId, datasetId);
    }

    @GetMapping("/{datasetId}/items/{itemId}")
    public Mono<ResponseEntity<DatasetItem>> getItem(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID itemId
    ) {
        return service.getItem(projectId, datasetId, itemId)
            .map(PushDatasetController::itemResponse);
    }

    @PostMapping("/{datasetId}/items")
    public Mono<ResponseEntity<DatasetItem>> createItem(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestBody CreateItemRequest request
    ) {
        return service.createItem(projectId, datasetId, request).map(item -> ResponseEntity
            .created(URI.create("/api/v1/projects/%s/push-quality/datasets/%s/items/%s"
                .formatted(projectId, datasetId, item.id())))
            .eTag(itemEtag(item.revision()))
            .body(item));
    }

    @PatchMapping("/{datasetId}/items/{itemId}")
    public Mono<ResponseEntity<DatasetItem>> updateItem(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID itemId,
        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
        @RequestBody UpdateItemRequest request
    ) {
        return service.updateItem(projectId, datasetId, itemId, ifMatch, request)
            .map(PushDatasetController::itemResponse);
    }

    @DeleteMapping("/{datasetId}/items/{itemId}")
    public Mono<ResponseEntity<Void>> archiveItem(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID itemId,
        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch
    ) {
        return service.archiveItem(projectId, datasetId, itemId, ifMatch)
            .thenReturn(ResponseEntity.noContent().build());
    }

    @PostMapping("/{datasetId}/quality-runs")
    public Mono<ResponseEntity<QualityRun>> calculateQuality(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestBody CalculateQualityRequest request
    ) {
        return service.calculateQuality(projectId, datasetId, request)
            .map(run -> ResponseEntity.status(HttpStatus.CREATED).body(run));
    }

    private static ResponseEntity<Dataset> datasetResponse(Dataset dataset) {
        return ResponseEntity.ok().eTag(datasetEtag(dataset.revision())).body(dataset);
    }

    private static ResponseEntity<DatasetItem> itemResponse(DatasetItem item) {
        return ResponseEntity.ok().eTag(itemEtag(item.revision())).body(item);
    }

    private static String datasetEtag(long revision) {
        return "\"push-dataset-%d\"".formatted(revision);
    }

    private static String itemEtag(long revision) {
        return "\"push-dataset-item-%d\"".formatted(revision);
    }
}
