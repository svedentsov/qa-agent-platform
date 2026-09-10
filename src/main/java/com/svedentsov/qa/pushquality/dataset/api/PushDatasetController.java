package com.svedentsov.qa.pushquality.dataset.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetEtag;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportCommitService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.ExportFormat;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.OracleProfile;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportStagingPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetItemsQueryParser;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetCatalogService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyPublicationService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReviewCommandService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalReadPort;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetCatalogContracts;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewDecision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.AdjudicateItem;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.CreateDataset;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.CreateItem;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.DatasetCommandResult;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.DatasetPatch;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.ItemCommandResult;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.ItemPatch;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.ItemReviewCommandResult;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.ReadinessPreflightResult;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.ReadyPublicationResult;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.ReviewItem;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.Locale;
import java.util.stream.Collectors;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY;

/**
 * Canonical project-scoped HTTP boundary for the temporal dataset aggregate.
 *
 * <p>It owns transport parsing and projections only. All project authorization,
 * permission decisions, temporal reads, mutations and audit writes stay in the
 * application services. The previous colon-suffixed idempotency routes are not
 * retained as aliases.</p>
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-quality")
@Tag(name = "Push Quality Datasets")
public final class PushDatasetController {

    private static final Set<String> CREATE_DATASET_FIELDS = Set.of(
        "name",
        "description",
        "purpose",
        "targetEvaluatorCode",
        "anchorEvaluatorVersionId"
    );
    private static final Set<String> CREATE_ITEM_FIELDS = Set.of(
        "input",
        "expectedResult",
        "initialLabelStatus"
    );
    private static final Set<String> REVIEW_FIELDS = Set.of(
        "decision",
        "reasonCode"
    );
    private static final Set<String> ADJUDICATE_FIELDS = Set.of("reasonCode");

    private final PushDatasetReadService reads;
    private final PushDatasetCatalogService catalogReads;
    private final PushDatasetTemporalMutationService commands;
    private final PushDatasetReviewCommandService reviews;
    private final PushDatasetReadyPublicationService publications;
    private final PushDatasetCapabilitiesService capabilities;
    private final PushDatasetItemsQueryParser queryParser;
    private final PushDatasetImportService imports;
    private final PushDatasetImportCommitService importCommits;
    private final PushDatasetExportService exports;

    @Autowired
    public PushDatasetController(
        PushDatasetReadService reads,
        PushDatasetCatalogService catalogReads,
        PushDatasetTemporalMutationService commands,
        PushDatasetReviewCommandService reviews,
        PushDatasetReadyPublicationService publications,
        PushDatasetCapabilitiesService capabilities,
        PushDatasetImportService imports,
        PushDatasetImportCommitService importCommits,
        PushDatasetExportService exports
    ) {
        this(
            reads,
            catalogReads,
            commands,
            reviews,
            publications,
            capabilities,
            imports,
            importCommits,
            exports,
            new PushDatasetItemsQueryParser()
        );
    }

    PushDatasetController(
        PushDatasetReadService reads,
        PushDatasetCatalogService catalogReads,
        PushDatasetTemporalMutationService commands,
        PushDatasetReviewCommandService reviews,
        PushDatasetReadyPublicationService publications,
        PushDatasetCapabilitiesService capabilities,
        PushDatasetImportService imports,
        PushDatasetImportCommitService importCommits,
        PushDatasetExportService exports,
        PushDatasetItemsQueryParser queryParser
    ) {
        this.reads = Objects.requireNonNull(reads, "reads");
        this.catalogReads = Objects.requireNonNull(catalogReads, "catalogReads");
        this.commands = Objects.requireNonNull(commands, "commands");
        this.reviews = Objects.requireNonNull(reviews, "reviews");
        this.publications = Objects.requireNonNull(publications, "publications");
        this.capabilities = Objects.requireNonNull(capabilities, "capabilities");
        this.imports = Objects.requireNonNull(imports, "imports");
        this.importCommits = Objects.requireNonNull(importCommits, "importCommits");
        this.exports = Objects.requireNonNull(exports, "exports");
        this.queryParser = Objects.requireNonNull(queryParser, "queryParser");
    }

    @Operation(operationId = "listPushDatasets")
    @GetMapping(value = "/datasets", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushDatasetCatalogContracts.Catalog>> catalog(
        @PathVariable UUID projectId
    ) {
        return catalogReads.list(projectId)
            .map(value -> noStore(value, catalogEtag(value)));
    }

    @Operation(operationId = "getPushDatasetCapabilities")
    @GetMapping(value = "/dataset-capabilities", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushDatasetApiDtos.Capabilities>> capabilities(
        @PathVariable UUID projectId
    ) {
        return capabilities.capabilities(projectId)
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(value));
    }

    @Operation(operationId = "createPushDataset")
    @PostMapping(
        value = "/datasets",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<PushDatasetApiDtos.DatasetCommand>> createDataset(
        @PathVariable UUID projectId,
        @RequestBody ObjectNode request
    ) {
        return Mono.defer(() -> commands.createDataset(
                projectId,
                createDatasetRequest(request)
            ))
            .map(result -> ResponseEntity
                .created(datasetLocation(projectId, result.datasetId()))
                .cacheControl(CacheControl.noStore())
                .eTag(result.etag())
                .body(datasetCommand(result)));
    }

    @Operation(operationId = "getPushDataset")
    @GetMapping(value = "/datasets/{datasetId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushDatasetApiDtos.Detail>> detail(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestParam(name = "revision", required = false) String revision
    ) {
        return Mono.defer(() -> {
            Long requestedRevision = optionalRevision(revision);
            return Mono.zip(
                reads.detail(projectId, datasetId, requestedRevision),
                capabilities.capabilities(projectId)
            );
        }).map(values -> {
            PushDatasetReadService.Detail value = values.getT1();
            return noStore(
                detail(value, values.getT2()),
                PushDatasetEtag.forRevision(value.descriptor().resolvedRevision())
            );
        });
    }

    @Operation(operationId = "patchPushDataset")
    @PatchMapping(
        value = "/datasets/{datasetId}",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<PushDatasetApiDtos.DatasetCommand>> patchDataset(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
        @RequestBody ObjectNode patch
    ) {
        return commands.patchDataset(
                projectId,
                datasetId,
                ifMatch,
                new DatasetPatch(patch)
            )
            .map(result -> commandResponse(datasetCommand(result), result.etag()));
    }

    @Operation(operationId = "archivePushDataset")
    @PostMapping(value = "/datasets/{datasetId}/archive", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushDatasetApiDtos.DatasetCommand>> archiveDataset(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch
    ) {
        return commands.archiveDataset(projectId, datasetId, ifMatch)
            .map(result -> commandResponse(datasetCommand(result), result.etag()));
    }

    @Operation(operationId = "restorePushDataset")
    @PostMapping(value = "/datasets/{datasetId}/restore", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushDatasetApiDtos.DatasetCommand>> restoreDataset(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch
    ) {
        return commands.restoreDataset(projectId, datasetId, ifMatch)
            .map(result -> commandResponse(datasetCommand(result), result.etag()));
    }

    @Operation(operationId = "deletePushDataset")
    @DeleteMapping(value = "/datasets/{datasetId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushDatasetApiDtos.DatasetCommand>> deleteDataset(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch
    ) {
        return commands.tombstoneDataset(projectId, datasetId, ifMatch)
            .map(result -> commandResponse(datasetCommand(result), result.etag()));
    }

    @Operation(operationId = "listPushDatasetRevisions")
    @GetMapping(value = "/datasets/{datasetId}/revisions", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushDatasetApiDtos.RevisionHistory>> revisions(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId
    ) {
        return reads.detail(projectId, datasetId, null)
            .flatMap(current -> reads.revisions(projectId, datasetId)
                .map(PushDatasetController::revision)
                .collectList()
                .map(values -> noStore(
                    new PushDatasetApiDtos.RevisionHistory(
                        datasetId,
                        current.descriptor().resolvedRevision(),
                        values
                    ),
                    PushDatasetEtag.forRevision(current.descriptor().resolvedRevision())
                )));
    }

    @Operation(operationId = "preflightPushDatasetReadiness")
    @PostMapping(value = "/datasets/{datasetId}/ready-preflight", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushDatasetApiDtos.ReadinessPreflight>> preflight(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId
    ) {
        return reviews.preflightReadiness(projectId, datasetId)
            .map(result -> commandResponse(readiness(result), result.etag()));
    }

    @Operation(operationId = "publishPushDatasetReadyManifest")
    @PostMapping(value = "/datasets/{datasetId}/publish", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushDatasetApiDtos.ReadyPublication>> publish(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch
    ) {
        return publications.publishReady(projectId, datasetId, ifMatch)
            .map(result -> commandResponse(readyPublication(result), result.etag()));
    }

    @Operation(operationId = "stagePushDatasetCsvImport")
    @PostMapping(
        value = "/datasets/{datasetId}/imports",
        consumes = "text/csv",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<PushDatasetApiDtos.ImportJob>> stageCsvImport(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
        @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
        @RequestBody Flux<DataBuffer> body
    ) {
        return imports.stage(
                projectId,
                datasetId,
                ifMatch,
                idempotencyKey,
                body
            )
            .map(result -> ResponseEntity
                .status(HttpStatus.CREATED)
                .location(importLocation(
                    projectId,
                    datasetId,
                    result.importJobId()
                ))
                .cacheControl(CacheControl.noStore())
                .eTag(PushDatasetEtag.forRevision(result.baseRevision()))
                .body(importJob(result)));
    }

    @Operation(operationId = "commitPushDatasetImport")
    @PostMapping(
        value = "/datasets/{datasetId}/imports/{importJobId}/commit",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<PushDatasetApiDtos.ImportJob>> commitImport(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID importJobId,
        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch
    ) {
        return importCommits.commit(projectId, datasetId, importJobId, ifMatch)
            .map(result -> noStore(importJob(result), importEtag(result)));
    }

    @Operation(operationId = "getPushDatasetImport")
    @GetMapping(
        value = "/datasets/{datasetId}/imports/{importJobId}",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<PushDatasetApiDtos.ImportJob>> importJob(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID importJobId
    ) {
        return imports.findJob(projectId, datasetId, importJobId)
            .map(result -> noStore(
                importJob(result),
                importEtag(result)
            ));
    }

    @Operation(operationId = "getPushDatasetImportReport")
    @GetMapping(
        value = "/datasets/{datasetId}/imports/{importJobId}/report",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<PushDatasetApiDtos.ImportReport>> importReport(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID importJobId,
        @RequestParam(name = "afterRowNumber", defaultValue = "0") int afterRowNumber,
        @RequestParam(name = "limit", defaultValue = "100") int limit
    ) {
        return imports.protectedReport(
                projectId,
                datasetId,
                importJobId,
                afterRowNumber,
                limit
            )
            .map(result -> noStore(
                importReport(result),
                importEtag(result.job())
            ));
    }

    @Operation(operationId = "createPushDatasetExport")
    @PostMapping(
        value = "/datasets/{datasetId}/exports",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<PushDatasetApiDtos.ExportJob>> createExport(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestHeader(value = "Idempotency-Key", required = false)
        String idempotencyKey,
        @RequestParam MultiValueMap<String, String> parameters
    ) {
        return Mono.<PushDatasetExportService.RequestedExport>defer(() -> {
            ExportRequest request = exportRequest(parameters);
            return exports.request(
                projectId,
                datasetId,
                itemsQuery(projectId, datasetId, request.queryParameters()),
                request.format(),
                request.oracleProfile(),
                idempotencyKey
            );
        }).map(result -> ResponseEntity.status(HttpStatus.ACCEPTED)
            .location(exportLocation(
                projectId,
                datasetId,
                result.job().exportJobId()
            ))
            .cacheControl(CacheControl.noStore())
            .body(exportJob(result.job())));
    }

    @Operation(operationId = "getPushDatasetExport")
    @GetMapping(
        value = "/datasets/{datasetId}/exports/{exportJobId}",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<PushDatasetApiDtos.ExportJob>> exportJob(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID exportJobId
    ) {
        return exports.findJob(projectId, datasetId, exportJobId)
            .map(result -> noStore(
                exportJob(result),
                PushDatasetEtag.forRevision(result.resolvedRevision())
            ));
    }

    @Operation(operationId = "downloadPushDatasetExport")
    @GetMapping(
        value = "/datasets/{datasetId}/exports/{exportJobId}/download",
        produces = MediaType.APPLICATION_OCTET_STREAM_VALUE
    )
    public Mono<ResponseEntity<Flux<DataBuffer>>> downloadExport(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID exportJobId
    ) {
        return exports.download(projectId, datasetId, exportJobId)
            .map(result -> {
                byte[] payload = result.payload();
                return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .contentLength(payload.length)
                    .cacheControl(CacheControl.noStore())
                    .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        exportAttachment(result.job())
                    )
                    .header(
                        "X-Push-Dataset-Export-Contract",
                        PushDatasetExportService.EXPORT_CONTRACT_VERSION
                    )
                    .header(
                        "X-Push-Dataset-Export-Manifest-Sha256",
                        result.job().manifestSha256()
                    )
                    .body(Flux.just(
                        DefaultDataBufferFactory.sharedInstance.wrap(payload)
                    ));
            });
    }

    @Operation(operationId = "listPushDatasetItems")
    @GetMapping(value = "/datasets/{datasetId}/items", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushDatasetApiDtos.ItemPage>> items(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestParam MultiValueMap<String, String> parameters
    ) {
        return Mono.defer(() -> reads.items(itemsQuery(projectId, datasetId, parameters)))
            .map(value -> noStore(
                itemPage(value),
                PushDatasetEtag.forRevision(value.resolvedRevision())
            ));
    }

    @Operation(operationId = "createPushDatasetItem")
    @PostMapping(
        value = "/datasets/{datasetId}/items",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<PushDatasetApiDtos.ItemCommand>> createItem(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
        @RequestBody ObjectNode request
    ) {
        return Mono.defer(() -> commands.createItem(
                projectId,
                datasetId,
                ifMatch,
                createItemRequest(request)
            ))
            .map(result -> ResponseEntity
                .status(HttpStatus.CREATED)
                .location(itemLocation(projectId, datasetId, result.itemId()))
                .cacheControl(CacheControl.noStore())
                .eTag(result.etag())
                .body(itemCommand(result)));
    }

    @Operation(operationId = "getPushDatasetItem")
    @GetMapping(value = "/datasets/{datasetId}/items/{itemId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushDatasetApiDtos.Item>> item(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID itemId,
        @RequestParam(name = "revision", required = false) String revision
    ) {
        return Mono.defer(() -> reads.item(
                projectId,
                datasetId,
                itemId,
                optionalRevision(revision)
            ))
            .map(value -> noStore(
                item(value),
                PushDatasetEtag.forRevision(value.resolvedRevision())
            ));
    }

    @Operation(operationId = "patchPushDatasetItem")
    @PatchMapping(
        value = "/datasets/{datasetId}/items/{itemId}",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<PushDatasetApiDtos.ItemCommand>> patchItem(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID itemId,
        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
        @RequestBody ObjectNode patch
    ) {
        return commands.patchItem(projectId, datasetId, itemId, ifMatch, new ItemPatch(patch))
            .map(result -> commandResponse(itemCommand(result), result.etag()));
    }

    @Operation(operationId = "archivePushDatasetItem")
    @PostMapping(value = "/datasets/{datasetId}/items/{itemId}/archive", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushDatasetApiDtos.ItemCommand>> archiveItem(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID itemId,
        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch
    ) {
        return commands.archiveItem(projectId, datasetId, itemId, ifMatch)
            .map(result -> commandResponse(itemCommand(result), result.etag()));
    }

    @Operation(operationId = "restorePushDatasetItem")
    @PostMapping(value = "/datasets/{datasetId}/items/{itemId}/restore", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushDatasetApiDtos.ItemCommand>> restoreItem(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID itemId,
        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch
    ) {
        return commands.restoreItem(projectId, datasetId, itemId, ifMatch)
            .map(result -> commandResponse(itemCommand(result), result.etag()));
    }

    @Operation(operationId = "deletePushDatasetItem")
    @DeleteMapping(value = "/datasets/{datasetId}/items/{itemId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushDatasetApiDtos.ItemCommand>> deleteItem(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID itemId,
        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch
    ) {
        return commands.tombstoneItem(projectId, datasetId, itemId, ifMatch)
            .map(result -> commandResponse(itemCommand(result), result.etag()));
    }

    @Operation(operationId = "labelPushDatasetItem")
    @PostMapping(value = "/datasets/{datasetId}/items/{itemId}/label", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushDatasetApiDtos.ItemReviewCommand>> labelItem(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID itemId,
        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch
    ) {
        return reviews.labelItem(projectId, datasetId, itemId, ifMatch)
            .map(result -> commandResponse(itemReviewCommand(result), result.etag()));
    }

    @Operation(operationId = "reviewPushDatasetItem")
    @PostMapping(
        value = "/datasets/{datasetId}/items/{itemId}/review",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<PushDatasetApiDtos.ItemReviewCommand>> reviewItem(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID itemId,
        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
        @RequestBody ObjectNode request
    ) {
        return Mono.defer(() -> reviews.reviewItem(
                projectId,
                datasetId,
                itemId,
                ifMatch,
                reviewRequest(request)
            ))
            .map(result -> commandResponse(itemReviewCommand(result), result.etag()));
    }

    @Operation(operationId = "adjudicatePushDatasetItem")
    @PostMapping(
        value = "/datasets/{datasetId}/items/{itemId}/adjudicate",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<PushDatasetApiDtos.ItemReviewCommand>> adjudicateItem(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID itemId,
        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
        @RequestBody ObjectNode request
    ) {
        return Mono.defer(() -> reviews.adjudicateItem(
                projectId,
                datasetId,
                itemId,
                ifMatch,
                adjudicationRequest(request)
            ))
            .map(result -> commandResponse(itemReviewCommand(result), result.etag()));
    }

    @Operation(operationId = "getPushDatasetItemDiff")
    @GetMapping(value = "/datasets/{datasetId}/items/{itemId}/diff", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushDatasetApiDtos.ItemDiff>> itemDiff(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID itemId,
        @RequestParam(name = "from") String from,
        @RequestParam(name = "to") String to
    ) {
        return Mono.defer(() -> {
            long fromRevision = requiredRevision(from);
            long toRevision = requiredRevision(to);
            return reads.diff(projectId, datasetId, itemId, fromRevision, toRevision)
                .map(value -> noStore(
                    itemDiff(value),
                    PushDatasetEtag.forRevision(toRevision)
                ));
        });
    }

    @Operation(operationId = "getPushDatasetItemFacets")
    @GetMapping(value = "/datasets/{datasetId}/item-facets", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushDatasetApiDtos.Facets>> facets(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @RequestParam MultiValueMap<String, String> parameters
    ) {
        return Mono.defer(() -> reads.facets(itemsQuery(projectId, datasetId, parameters)))
            .map(value -> noStore(
                facets(value),
                PushDatasetEtag.forRevision(value.resolvedRevision())
            ));
    }

    @Operation(operationId = "getPushDatasetItemNeighbors")
    @GetMapping(value = "/datasets/{datasetId}/items/{itemId}/neighbors", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushDatasetApiDtos.Neighbors>> neighbors(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID itemId,
        @RequestParam MultiValueMap<String, String> parameters
    ) {
        return Mono.defer(() -> reads.neighbors(itemsQuery(projectId, datasetId, parameters), itemId))
            .map(value -> noStore(
                neighbors(value),
                PushDatasetEtag.forRevision(value.resolvedRevision())
            ));
    }

    private static PushDatasetApiDtos.Detail detail(
        PushDatasetReadService.Detail source,
        PushDatasetApiDtos.Capabilities capabilities
    ) {
        PushDatasetTemporalReadPort.DatasetRevision descriptor = source.descriptor();
        return new PushDatasetApiDtos.Detail(
            descriptor.projectId(),
            descriptor.datasetId(),
            descriptor.resolvedRevision(),
            descriptor.datasetKey(),
            descriptor.name(),
            descriptor.description(),
            descriptor.purpose(),
            source.identity().targetEvaluatorCode(),
            source.identity().anchorEvaluatorVersionId(),
            descriptor.status(),
            descriptor.lifecycle(),
            source.historical(),
            subject(descriptor),
            links(descriptor.projectId(), descriptor.datasetId()),
            capabilities
        );
    }

    private static PushDatasetApiDtos.Subject subject(
        PushDatasetTemporalReadPort.DatasetRevision source
    ) {
        return new PushDatasetApiDtos.Subject(
            source.subjectType(),
            source.adapterVersion(),
            schemaReference(source.inputSchema()),
            schemaReference(source.expectedOutputSchema()),
            schemaReference(source.oracleSchema()),
            schemaReference(source.metricSet())
        );
    }

    private static PushDatasetApiDtos.SchemaReference schemaReference(
        PushDatasetTemporalReadPort.SchemaReference source
    ) {
        return new PushDatasetApiDtos.SchemaReference(
            source.id(),
            source.version(),
            source.fingerprint()
        );
    }

    private static PushDatasetApiDtos.DatasetLinks links(UUID projectId, UUID datasetId) {
        String root = "/api/v1/projects/%s/push-quality/datasets/%s"
            .formatted(projectId, datasetId);
        return new PushDatasetApiDtos.DatasetLinks(
            root,
            root + "/items",
            root + "/revisions",
            root + "/item-facets",
            root + "/ready-preflight",
            root + "/publish",
            root + "/imports",
            root + "/exports"
        );
    }

    private static PushDatasetApiDtos.ImportJob importJob(
        PushDatasetImportStagingPort.ImportJob source
    ) {
        return new PushDatasetApiDtos.ImportJob(
            source.importJobId(),
            source.datasetId(),
            source.baseRevision(),
            source.committedRevision(),
            source.status(),
            source.sourceSizeBytes(),
            source.sourceSha256(),
            source.stagedRowCount(),
            source.validRowCount(),
            source.invalidRowCount(),
            source.failureCode(),
            source.failureReportSha256(),
            source.createdAt(),
            source.completedAt(),
            importLinks(
                source.projectId(),
                source.datasetId(),
                source.importJobId()
            )
        );
    }

    private static PushDatasetApiDtos.ImportReport importReport(
        PushDatasetImportService.ProtectedReport source
    ) {
        return new PushDatasetApiDtos.ImportReport(
            source.job().importJobId(),
            source.job().failureReportSha256(),
            source.failures().stream()
                .map(row -> new PushDatasetApiDtos.ImportFailure(
                    row.sourceRowNumber(),
                    row.failureCode(),
                    row.failurePath()
                ))
                .toList(),
            source.nextAfterRowNumber()
        );
    }

    private static PushDatasetApiDtos.ExportJob exportJob(
        PushDatasetExportPort.ExportJob source
    ) {
        return new PushDatasetApiDtos.ExportJob(
            source.exportJobId(),
            source.datasetId(),
            source.resolvedRevision(),
            source.format().name(),
            source.oracleProfile().name(),
            source.queryFingerprint(),
            source.status().name(),
            source.exportedRowCount(),
            source.artifactSha256(),
            source.artifactSizeBytes(),
            source.manifestSha256(),
            source.failureCode(),
            source.createdAt(),
            source.completedAt(),
            source.retentionExpiresAt(),
            exportLinks(
                source.projectId(),
                source.datasetId(),
                source.exportJobId()
            )
        );
    }

    private static PushDatasetApiDtos.ImportLinks importLinks(
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    ) {
        String root = "/api/v1/projects/%s/push-quality/datasets/%s/imports/%s"
            .formatted(projectId, datasetId, importJobId);
        return new PushDatasetApiDtos.ImportLinks(
            root,
            root + "/report",
            root + "/commit"
        );
    }

    private static PushDatasetApiDtos.ExportLinks exportLinks(
        UUID projectId,
        UUID datasetId,
        UUID exportJobId
    ) {
        String root = "/api/v1/projects/%s/push-quality/datasets/%s/exports/%s"
            .formatted(projectId, datasetId, exportJobId);
        return new PushDatasetApiDtos.ExportLinks(root, root + "/download");
    }

    private static String importEtag(
        PushDatasetImportStagingPort.ImportJob source
    ) {
        long revision = source.committedRevision() == null
            ? source.baseRevision()
            : source.committedRevision();
        return PushDatasetEtag.forRevision(revision);
    }

    private static PushDatasetApiDtos.DatasetCommand datasetCommand(
        DatasetCommandResult source
    ) {
        return new PushDatasetApiDtos.DatasetCommand(
            source.datasetId(),
            source.revision(),
            source.lifecycle().name()
        );
    }

    private static PushDatasetApiDtos.ItemCommand itemCommand(ItemCommandResult source) {
        return new PushDatasetApiDtos.ItemCommand(
            source.datasetId(),
            source.itemId(),
            source.revision(),
            source.lifecycle().name()
        );
    }

    private static PushDatasetApiDtos.ItemReviewCommand itemReviewCommand(
        ItemReviewCommandResult source
    ) {
        return new PushDatasetApiDtos.ItemReviewCommand(
            source.datasetId(),
            source.itemId(),
            source.revision(),
            source.labelStatus().name(),
            source.reviewState().name(),
            source.adjudicationState().name()
        );
    }

    private static PushDatasetApiDtos.Revision revision(
        PushDatasetTemporalReadPort.DatasetRevisionSummary source
    ) {
        return new PushDatasetApiDtos.Revision(
            source.descriptorVersionId(),
            source.revision(),
            source.validFromRevision(),
            source.validToRevision(),
            source.status(),
            source.changeType(),
            source.createdAt()
        );
    }

    private static PushDatasetApiDtos.ItemPage itemPage(
        PushDatasetReadService.ItemPage source
    ) {
        return new PushDatasetApiDtos.ItemPage(
            source.resolvedRevision(),
            source.queryFingerprint(),
            source.items().stream().map(PushDatasetController::item).toList(),
            source.totalCount(),
            source.hasMore(),
            source.nextCursor(),
            source.offset()
        );
    }

    private static PushDatasetApiDtos.Item item(PushDatasetReadService.ItemView source) {
        return new PushDatasetApiDtos.Item(
            source.itemId(),
            source.itemVersionId(),
            source.resolvedRevision(),
            source.itemKey(),
            source.input(),
            source.oracle(),
            source.oracleVisible(),
            source.slices(),
            source.labelStatus(),
            source.reviewState(),
            source.adjudicationState(),
            source.lifecycle(),
            source.sourceType(),
            source.updatedAt()
        );
    }

    private static PushDatasetApiDtos.ItemDiff itemDiff(
        PushDatasetReadService.ItemDiff source
    ) {
        return new PushDatasetApiDtos.ItemDiff(
            item(source.from()),
            item(source.to()),
            source.changedFields().stream()
                .map(Enum::name)
                .collect(Collectors.toUnmodifiableSet())
        );
    }

    private static PushDatasetApiDtos.Facets facets(PushDatasetReadService.Facets source) {
        return new PushDatasetApiDtos.Facets(
            source.resolvedRevision(),
            source.queryFingerprint(),
            source.values().stream()
                .map(value -> new PushDatasetApiDtos.FacetValues(
                    value.facet().name(),
                    value.values().stream()
                        .map(count -> new PushDatasetApiDtos.FacetCount(
                            count.key(),
                            count.count()
                        ))
                        .toList()
                ))
                .toList()
        );
    }

    private static PushDatasetApiDtos.Neighbors neighbors(
        PushDatasetReadService.Neighbors source
    ) {
        return new PushDatasetApiDtos.Neighbors(
            source.resolvedRevision(),
            source.queryFingerprint(),
            source.previousItemId(),
            source.nextItemId()
        );
    }

    private static PushDatasetApiDtos.ReadinessPreflight readiness(
        ReadinessPreflightResult source
    ) {
        return new PushDatasetApiDtos.ReadinessPreflight(
            source.datasetId(),
            source.revision(),
            source.ready(),
            source.activeItemCount(),
            source.finalItemCount(),
            source.reviewPolicyVersion(),
            source.coveragePolicyVersion(),
            source.gaps().stream()
                .map(gap -> new PushDatasetApiDtos.ReadinessGap(
                    gap.itemId(),
                    gap.reasonCode(),
                    gap.sliceId(),
                    gap.requiredCount(),
                    gap.actualCount()
                ))
                .toList()
        );
    }

    private static PushDatasetApiDtos.ReadyPublication readyPublication(
        ReadyPublicationResult source
    ) {
        return new PushDatasetApiDtos.ReadyPublication(
            source.datasetId(),
            source.manifestId(),
            source.revision(),
            source.manifestSha256(),
            source.itemCount()
        );
    }

    private PushDatasetItemsQuery itemsQuery(
        UUID projectId,
        UUID datasetId,
        Map<String, ? extends List<String>> parameters
    ) {
        try {
            return queryParser.parse(projectId, datasetId, parameters);
        } catch (PushDatasetItemsQuery.ValidationException error) {
            throw failure(BAD_REQUEST, error.code());
        }
    }

    private static ExportRequest exportRequest(
        MultiValueMap<String, String> parameters
    ) {
        if (parameters == null) {
            throw failure(
                BAD_REQUEST,
                "PUSH_DATASET_EXPORT_REQUEST_INVALID"
            );
        }
        Map<String, List<String>> queryParameters = new LinkedHashMap<>();
        String rawFormat = null;
        String rawOracleProfile = null;
        for (Map.Entry<String, List<String>> parameter : parameters.entrySet()) {
            String name = parameter.getKey();
            if ("format".equals(name)) {
                rawFormat = exportScalar(
                    parameter.getValue(),
                    "PUSH_DATASET_EXPORT_FORMAT_INVALID"
                );
            } else if ("oracleProfile".equals(name)) {
                rawOracleProfile = exportScalar(
                    parameter.getValue(),
                    "PUSH_DATASET_EXPORT_ORACLE_PROFILE_INVALID"
                );
            } else {
                queryParameters.put(
                    name,
                    List.copyOf(Objects.requireNonNull(
                        parameter.getValue(),
                        "parameter values"
                    ))
                );
            }
        }
        if (rawFormat == null) {
            throw failure(
                BAD_REQUEST,
                "PUSH_DATASET_EXPORT_FORMAT_REQUIRED"
            );
        }
        ExportFormat format;
        try {
            format = ExportFormat.valueOf(
                rawFormat.trim().toUpperCase(Locale.ROOT)
            );
        } catch (IllegalArgumentException error) {
            throw failure(
                BAD_REQUEST,
                "PUSH_DATASET_EXPORT_FORMAT_INVALID"
            );
        }
        OracleProfile oracleProfile;
        try {
            oracleProfile = rawOracleProfile == null
                ? OracleProfile.REDACTED
                : OracleProfile.valueOf(
                    rawOracleProfile.trim().toUpperCase(Locale.ROOT)
                );
        } catch (IllegalArgumentException error) {
            throw failure(
                BAD_REQUEST,
                "PUSH_DATASET_EXPORT_ORACLE_PROFILE_INVALID"
            );
        }
        return new ExportRequest(
            Map.copyOf(queryParameters),
            format,
            oracleProfile
        );
    }

    private static String exportScalar(
        List<String> values,
        String failureCode
    ) {
        if (values == null || values.size() != 1 || values.get(0) == null
            || values.get(0).isBlank()) {
            throw failure(BAD_REQUEST, failureCode);
        }
        return values.get(0);
    }

    private static CreateDataset createDatasetRequest(ObjectNode request) {
        requireOnly(request, CREATE_DATASET_FIELDS, "PUSH_DATASET_CREATE_REQUEST_INVALID");
        return new CreateDataset(
            nullableText(request, "name", "PUSH_DATASET_NAME_INVALID"),
            nullableText(request, "description", "PUSH_DATASET_DESCRIPTION_INVALID"),
            requiredEnum(
                request,
                "purpose",
                DatasetPurpose.class,
                "PUSH_DATASET_PURPOSE_INVALID"
            ),
            nullableText(
                request,
                "targetEvaluatorCode",
                "PUSH_DATASET_CREATE_REQUEST_INVALID"
            ),
            nullableUuid(
                request,
                "anchorEvaluatorVersionId",
                "PUSH_DATASET_CREATE_REQUEST_INVALID"
            )
        );
    }

    private static CreateItem createItemRequest(ObjectNode request) {
        requireOnly(request, CREATE_ITEM_FIELDS, "PUSH_DATASET_CREATE_ITEM_REQUEST_INVALID");
        return new CreateItem(
            requiredObject(request, "input", "PUSH_DATASET_INPUT_REQUIRED"),
            requiredObject(
                request,
                "expectedResult",
                "PUSH_DATASET_EXPECTED_RESULT_REQUIRED"
            ),
            optionalEnum(
                request,
                "initialLabelStatus",
                LabelStatus.class,
                "PUSH_DATASET_INITIAL_LABEL_INVALID"
            )
        );
    }

    private static ReviewItem reviewRequest(ObjectNode request) {
        requireOnly(request, REVIEW_FIELDS, "PUSH_DATASET_REVIEW_REQUEST_INVALID");
        return new ReviewItem(
            requiredEnum(
                request,
                "decision",
                ReviewDecision.class,
                "PUSH_DATASET_REVIEW_DECISION_INVALID"
            ),
            requiredText(request, "reasonCode", "PUSH_DATASET_REVIEW_REASON_INVALID")
        );
    }

    private static AdjudicateItem adjudicationRequest(ObjectNode request) {
        requireOnly(
            request,
            ADJUDICATE_FIELDS,
            "PUSH_DATASET_ADJUDICATION_REQUEST_INVALID"
        );
        return new AdjudicateItem(requiredText(
            request,
            "reasonCode",
            "PUSH_DATASET_ADJUDICATION_REASON_INVALID"
        ));
    }

    private static ObjectNode requiredObject(
        ObjectNode request,
        String field,
        String code
    ) {
        JsonNode value = request.get(field);
        if (value == null || !value.isObject()) {
            throw failure(UNPROCESSABLE_ENTITY, code);
        }
        return ((ObjectNode) value).deepCopy();
    }

    private static String requiredText(
        ObjectNode request,
        String field,
        String code
    ) {
        String value = nullableText(request, field, code);
        if (value == null || value.isBlank()) {
            throw failure(UNPROCESSABLE_ENTITY, code);
        }
        return value;
    }

    private static String nullableText(
        ObjectNode request,
        String field,
        String code
    ) {
        JsonNode value = request.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw failure(UNPROCESSABLE_ENTITY, code);
        }
        return value.textValue();
    }

    private static UUID nullableUuid(
        ObjectNode request,
        String field,
        String code
    ) {
        String value = nullableText(request, field, code);
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException error) {
            throw failure(UNPROCESSABLE_ENTITY, code);
        }
    }

    private static <E extends Enum<E>> E requiredEnum(
        ObjectNode request,
        String field,
        Class<E> type,
        String code
    ) {
        E value = optionalEnum(request, field, type, code);
        if (value == null) {
            throw failure(UNPROCESSABLE_ENTITY, code);
        }
        return value;
    }

    private static <E extends Enum<E>> E optionalEnum(
        ObjectNode request,
        String field,
        Class<E> type,
        String code
    ) {
        String value = nullableText(request, field, code);
        if (value == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException error) {
            throw failure(UNPROCESSABLE_ENTITY, code);
        }
    }

    private static void requireOnly(
        ObjectNode value,
        Set<String> allowed,
        String code
    ) {
        value.fieldNames().forEachRemaining(field -> {
            if (!allowed.contains(field)) {
                throw failure(UNPROCESSABLE_ENTITY, code);
            }
        });
    }

    private static Long optionalRevision(String value) {
        return value == null ? null : requiredRevision(value);
    }

    private static long requiredRevision(String value) {
        if (value == null || value.isBlank()) {
            throw failure(BAD_REQUEST, "PUSH_DATASET_QUERY_REVISION_INVALID");
        }
        try {
            long result = Long.parseLong(value);
            if (result < 1) {
                throw failure(BAD_REQUEST, "PUSH_DATASET_QUERY_REVISION_INVALID");
            }
            return result;
        } catch (NumberFormatException error) {
            throw failure(BAD_REQUEST, "PUSH_DATASET_QUERY_REVISION_INVALID");
        }
    }

    private static <T> ResponseEntity<T> commandResponse(T body, String etag) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .eTag(etag)
            .body(body);
    }

    private static <T> ResponseEntity<T> noStore(T body, String etag) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .eTag(etag)
            .body(body);
    }

    private static String exportAttachment(
        PushDatasetExportPort.ExportJob job
    ) {
        String extension = job.format() == ExportFormat.CSV ? "csv" : "json";
        return "attachment; filename=\"dataset-" + job.datasetId()
            + "-revision-" + job.resolvedRevision() + "." + extension + "\"";
    }

    private static URI datasetLocation(UUID projectId, UUID datasetId) {
        return URI.create(
            "/api/v1/projects/%s/push-quality/datasets/%s"
                .formatted(projectId, datasetId)
        );
    }

    private static URI itemLocation(UUID projectId, UUID datasetId, UUID itemId) {
        return URI.create(
            "/api/v1/projects/%s/push-quality/datasets/%s/items/%s"
                .formatted(projectId, datasetId, itemId)
        );
    }

    private static URI importLocation(
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    ) {
        return URI.create(
            "/api/v1/projects/%s/push-quality/datasets/%s/imports/%s"
                .formatted(projectId, datasetId, importJobId)
        );
    }

    private static URI exportLocation(
        UUID projectId,
        UUID datasetId,
        UUID exportJobId
    ) {
        return URI.create(
            "/api/v1/projects/%s/push-quality/datasets/%s/exports/%s"
                .formatted(projectId, datasetId, exportJobId)
        );
    }

    private static String catalogEtag(PushDatasetCatalogContracts.Catalog catalog) {
        String coordinates = catalog.datasets().stream()
            .sorted(java.util.Comparator.comparing(
                PushDatasetCatalogContracts.Entry::id
            ))
            .map(entry -> entry.id() + ":" + entry.revision())
            .collect(Collectors.joining("|", catalog.projectId() + "|", ""));
        try {
            String digest = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(
                    coordinates.getBytes(StandardCharsets.UTF_8)
                )
            );
            return "\"push-dataset-catalog-" + digest.substring(0, 32) + "\"";
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException(
                "PUSH_DATASET_CATALOG_ETAG_UNAVAILABLE",
                error
            );
        }
    }

    private record ExportRequest(
        Map<String, List<String>> queryParameters,
        ExportFormat format,
        OracleProfile oracleProfile
    ) {
        private ExportRequest {
            queryParameters = Map.copyOf(Objects.requireNonNull(
                queryParameters,
                "queryParameters"
            ));
            Objects.requireNonNull(format, "format");
            Objects.requireNonNull(oracleProfile, "oracleProfile");
        }
    }

    private static PushQualityFailure failure(
        PushQualityFailure.FailureKind kind,
        String code
    ) {
        return new PushQualityFailure(kind, code);
    }
}
