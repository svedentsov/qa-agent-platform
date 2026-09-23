package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushCsvSpreadsheetSanitizer;
import com.svedentsov.qa.pushquality.application.PushExportFailure;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.*;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalReadPort.DatasetRevision;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalReadPort.ItemRevision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.OffsetPage;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.SortField;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_ORACLE_READ;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;

/**
 * Exact, revision-bound dataset export.
 *
 * <p>Small selections are materialized synchronously into the only permitted
 * PostgreSQL artifact store. Larger selections receive a durable pending job;
 * the later bounded worker is the sole processor for that path. No export
 * ever uses a filesystem spool, a second query contract or a legacy reader.</p>
 */
@Service
public final class PushDatasetExportService {

    public static final String EXPORT_CONTRACT_VERSION =
        "push-dataset-export-v1";
    public static final int SYNCHRONOUS_ROW_THRESHOLD = 1_000;
    private static final int EXPORT_PAGE_SIZE = 100;
    private static final int MAX_ASYNCHRONOUS_ROWS = 100_000;
    private static final int MAX_ASYNCHRONOUS_EXPORT_BYTES =
        64 * 1024 * 1024;
    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 200;
    private static final int MAX_RETURNED_SLICES = 50;
    private static final Duration RETENTION = Duration.ofHours(24);
    private static final String GENERATION_FAILED =
        "PUSH_DATASET_EXPORT_GENERATION_FAILED";
    private static final Pattern SLICE_CODE = Pattern.compile(
        "[A-Za-z][A-Za-z0-9_.:-]{0,119}"
    );
    private static final List<String> REDACTED_CSV_HEADER = List.of(
        "item_id",
        "item_version_id",
        "revision",
        "item_key",
        "input_json",
        "slices_json",
        "lifecycle",
        "source_type",
        "updated_at"
    );
    private static final List<String> PRIVILEGED_CSV_HEADER = List.of(
        "item_id",
        "item_version_id",
        "revision",
        "item_key",
        "input_json",
        "oracle_json",
        "slices_json",
        "label_status",
        "review_state",
        "adjudication_state",
        "lifecycle",
        "source_type",
        "updated_at"
    );

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final BackgroundAuthorizationService backgroundAuthorizations;
    private final PushDatasetTemporalReadPort reads;
    private final PushDatasetExportPort exports;
    private final PushArtifactStorePort artifacts;
    private final PushCsvSpreadsheetSanitizer spreadsheet;
    private final ObjectMapper mapper;
    private final Clock clock;

    public PushDatasetExportService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        BackgroundAuthorizationService backgroundAuthorizations,
        PushDatasetTemporalReadPort reads,
        PushDatasetExportPort exports,
        PushArtifactStorePort artifacts,
        PushCsvSpreadsheetSanitizer spreadsheet,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.backgroundAuthorizations = Objects.requireNonNull(
            backgroundAuthorizations,
            "backgroundAuthorizations"
        );
        this.reads = Objects.requireNonNull(reads, "reads");
        this.exports = Objects.requireNonNull(exports, "exports");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.spreadsheet = Objects.requireNonNull(spreadsheet, "spreadsheet");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<RequestedExport> request(
        UUID projectId,
        UUID datasetId,
        PushDatasetItemsQuery originalQuery,
        ExportFormat format,
        OracleProfile oracleProfile,
        String idempotencyKey
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(datasetId, "datasetId");
        Objects.requireNonNull(originalQuery, "originalQuery");
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(oracleProfile, "oracleProfile");
        if (!projectId.equals(originalQuery.projectId())
            || !datasetId.equals(originalQuery.datasetId())) {
            return Mono.error(failure(
                BAD_REQUEST,
                "PUSH_DATASET_EXPORT_QUERY_SCOPE_INVALID"
            ));
        }
        String key = idempotencyKey(idempotencyKey);
        PushDatasetItemsQuery query = originalQuery.withoutPagination();
        if (oracleProfile == OracleProfile.REDACTED
            && hasDerivedSideChannel(query)) {
            return Mono.error(failure(
                UNPROCESSABLE_ENTITY,
                "PUSH_DATASET_EXPORT_REDACTED_QUERY_FORBIDDEN"
            ));
        }
        return authorizeRead(projectId)
            .flatMap(identity -> requireOracleProfile(oracleProfile)
                .then(resolve(query))
                .flatMap(descriptor -> submit(
                    identity,
                    query,
                    descriptor,
                    format,
                    oracleProfile,
                    key
                )));
    }

    public Mono<ExportJob> findJob(
        UUID projectId,
        UUID datasetId,
        UUID exportJobId
    ) {
        requireCoordinates(projectId, datasetId, exportJobId);
        return authorizeRead(projectId)
            .then(exports.findJob(projectId, datasetId, exportJobId))
            .switchIfEmpty(exportNotFound());
    }

    public Mono<Download> download(
        UUID projectId,
        UUID datasetId,
        UUID exportJobId
    ) {
        requireCoordinates(projectId, datasetId, exportJobId);
        return authorizeRead(projectId)
            .then(exports.findJob(projectId, datasetId, exportJobId))
            .switchIfEmpty(exportNotFound())
            .flatMap(job -> authorizeDownload(job)
                .then(verifyDownloadable(job))
                .then(Mono.defer(() -> artifacts.readDatasetExportArtifact(
                    projectId,
                    datasetId,
                    exportJobId
                )))
                .flatMap(payload -> verifyArtifact(job, payload)
                    .thenReturn(new Download(job, payload))));
    }

    private Mono<RequestedExport> submit(
        PushActor identity,
        PushDatasetItemsQuery query,
        DatasetRevision descriptor,
        ExportFormat format,
        OracleProfile oracleProfile,
        String idempotencyKey
    ) {
        long revision = descriptor.resolvedRevision();
        boolean oracleVisible = oracleProfile == OracleProfile.PRIVILEGED;
        return reads.countItems(query, revision, oracleVisible)
            .flatMap(rowCount -> {
                if (rowCount < 0) {
                    return Mono.error(failure(
                        SERVICE_UNAVAILABLE,
                        "PUSH_DATASET_EXPORT_COUNT_INVALID"
                    ));
                }
                boolean synchronous = rowCount <= SYNCHRONOUS_ROW_THRESHOLD;
                Instant createdAt = clock.instant();
                return synchronous
                    ? createOrReplay(
                    identity,
                    query,
                    revision,
                    format,
                    oracleProfile,
                    idempotencyKey,
                    rowCount,
                    oracleVisible,
                    true,
                    createdAt,
                    null
                )
                    : captureWorkerAuthorization(
                    query.projectId(),
                    oracleProfile
                ).flatMap(authorization -> createOrReplay(
                    identity,
                    query,
                    revision,
                    format,
                    oracleProfile,
                    idempotencyKey,
                    rowCount,
                    oracleVisible,
                    false,
                    createdAt,
                    authorization
                ));
            });
    }

    private Mono<RequestedExport> createOrReplay(
        PushActor identity,
        PushDatasetItemsQuery query,
        long revision,
        ExportFormat format,
        OracleProfile oracleProfile,
        String idempotencyKey,
        long rowCount,
        boolean oracleVisible,
        boolean synchronous,
        Instant createdAt,
        WorkerAuthorization workerAuthorization
    ) {
        NewExportJob requested = new NewExportJob(
            query.projectId(),
            query.datasetId(),
            UUID.randomUUID(),
            revision,
            format,
            oracleProfile,
            query.fingerprint(revision),
            querySpec(query, revision),
            requestFingerprint(query, revision, format, oracleProfile),
            sha256(idempotencyKey),
            actor(identity),
            synchronous ? ExportStatus.RUNNING : ExportStatus.PENDING,
            createdAt,
            createdAt.plus(RETENTION),
            workerAuthorization
        );
        return exports.createOrReplay(requested)
            .flatMap(result -> {
                if (!result.requestMatches()) {
                    return Mono.error(failure(
                        CONFLICT,
                        "PUSH_DATASET_EXPORT_IDEMPOTENCY_CONFLICT"
                    ));
                }
                if (!result.newlyCreated() || !synchronous) {
                    return Mono.just(new RequestedExport(
                        result.job(),
                        result.newlyCreated()
                    ));
                }
                return materialize(
                    result.job(),
                    query,
                    rowCount,
                    oracleVisible
                ).map(job -> new RequestedExport(job, true));
            });
    }

    private Mono<WorkerAuthorization> captureWorkerAuthorization(
        UUID projectId,
        OracleProfile oracleProfile
    ) {
        AuthorizationResourceScope scope = AuthorizationResourceScope.project(
            projectId.toString()
        );
        return backgroundAuthorizations.capture(
                PUSH_QUALITY_DATASET_READ,
                scope
            )
            .flatMap(read -> oracleProfile == OracleProfile.PRIVILEGED
                ? backgroundAuthorizations.capture(
                PUSH_QUALITY_ORACLE_READ,
                scope
            ).map(oracle -> new WorkerAuthorization(read, oracle))
                : Mono.just(new WorkerAuthorization(read, null)));
    }

    private Mono<ExportJob> materialize(
        ExportJob job,
        PushDatasetItemsQuery query,
        long rowCount,
        boolean oracleVisible
    ) {
        return loadRows(query, job.resolvedRevision(), rowCount, oracleVisible)
            .flatMap(rows -> encode(job, rows)
                .flatMap(encoded -> artifacts.storeDatasetExportArtifact(
                    job.projectId(),
                    job.datasetId(),
                    job.exportJobId(),
                    encoded.payload(),
                    job.retentionExpiresAt()
                ).flatMap(artifact -> exports.complete(
                    job.projectId(),
                    job.datasetId(),
                    job.exportJobId(),
                    new ExportCompletion(
                        rows.size(),
                        artifact.plaintextSha256(),
                        artifact.plaintextBytes(),
                        encoded.manifestSha256(),
                        clock.instant()
                    )
                ))))
            .onErrorResume(error -> exports.fail(
                    job.projectId(),
                    job.datasetId(),
                    job.exportJobId(),
                    GENERATION_FAILED,
                    clock.instant()
                ).onErrorResume(ignored -> Mono.empty())
                .then(Mono.error(failure(
                    SERVICE_UNAVAILABLE,
                    GENERATION_FAILED
                ))));
    }

    /**
     * Internal P2-10 worker path. Its caller owns the durable IAM snapshot
     * revalidation; this method validates only immutable query/revision
     * binding and never reads an HTTP security context.
     */
    Mono<WorkerEncodedExport> materializeForWorker(ExportJob job) {
        Objects.requireNonNull(job, "job");
        return Mono.defer(() -> {
            PushDatasetItemsQuery query = queryFromJob(job);
            boolean oracleVisible = job.oracleProfile()
                == OracleProfile.PRIVILEGED;
            return reads.countItems(
                    query,
                    job.resolvedRevision(),
                    oracleVisible
                )
                .flatMap(rowCount -> {
                    if (rowCount < 0
                        || rowCount > MAX_ASYNCHRONOUS_ROWS) {
                        return Mono.error(workerFailure(
                            "PUSH_DATASET_EXPORT_ASYNC_ROW_LIMIT_EXCEEDED",
                            false
                        ));
                    }
                    return encodeAsync(
                        job,
                        query,
                        rowCount,
                        oracleVisible
                    );
                });
        }).onErrorMap(
            error -> error instanceof PushExportFailure
                ? error
                : workerFailure(
                "PUSH_DATASET_EXPORT_GENERATION_FAILED",
                true
            )
        );
    }

    private Mono<WorkerEncodedExport> encodeAsync(
        ExportJob job,
        PushDatasetItemsQuery query,
        long expectedCount,
        boolean oracleVisible
    ) {
        return Mono.using(
            () -> new AsyncEncoding(job, expectedCount),
            encoding -> streamRows(
                query,
                job.resolvedRevision(),
                expectedCount,
                oracleVisible
            )
                .publishOn(Schedulers.boundedElastic(), 1)
                .concatMap(row -> Mono.fromRunnable(
                    () -> encoding.write(row)
                ), 1)
                .then(Mono.fromCallable(encoding::finish)),
            AsyncEncoding::close
        ).subscribeOn(Schedulers.boundedElastic());
    }

    private Flux<ItemRevision> streamRows(
        PushDatasetItemsQuery query,
        long revision,
        long expectedCount,
        boolean oracleVisible
    ) {
        int pages = Math.toIntExact(
            (expectedCount + EXPORT_PAGE_SIZE - 1) / EXPORT_PAGE_SIZE
        );
        AtomicLong emitted = new AtomicLong();
        return Flux.range(0, pages)
            .concatMap(page -> reads.listItems(
                query.withPagination(new OffsetPage(page, EXPORT_PAGE_SIZE)),
                revision,
                oracleVisible
            ).take(EXPORT_PAGE_SIZE), 1)
            .doOnNext(ignored -> emitted.incrementAndGet())
            .concatWith(Mono.defer(() -> emitted.get() == expectedCount
                ? Mono.empty()
                : Mono.error(workerFailure(
                "PUSH_DATASET_EXPORT_SELECTION_CHANGED",
                false
            ))));
    }

    private Mono<List<ItemRevision>> loadRows(
        PushDatasetItemsQuery query,
        long revision,
        long expectedCount,
        boolean oracleVisible
    ) {
        if (expectedCount < 0 || expectedCount > SYNCHRONOUS_ROW_THRESHOLD) {
            return Mono.error(failure(
                SERVICE_UNAVAILABLE,
                "PUSH_DATASET_EXPORT_COUNT_INVALID"
            ));
        }
        int pages = Math.toIntExact(
            (expectedCount + EXPORT_PAGE_SIZE - 1) / EXPORT_PAGE_SIZE
        );
        return Flux.range(0, pages)
            .concatMap(page -> reads.listItems(
                query.withPagination(new OffsetPage(page, EXPORT_PAGE_SIZE)),
                revision,
                oracleVisible
            ).take(EXPORT_PAGE_SIZE), 1)
            .collectList()
            .flatMap(rows -> {
                Set<UUID> identifiers = new HashSet<>();
                rows.forEach(row -> identifiers.add(row.itemId()));
                if (rows.size() != expectedCount
                    || identifiers.size() != expectedCount) {
                    return Mono.error(failure(
                        SERVICE_UNAVAILABLE,
                        "PUSH_DATASET_EXPORT_SELECTION_CHANGED"
                    ));
                }
                return Mono.just(List.copyOf(rows));
            });
    }

    private Mono<EncodedExport> encode(
        ExportJob job,
        List<ItemRevision> rows
    ) {
        return Mono.fromCallable(() -> {
            ObjectNode manifest = manifest(job, rows.size());
            String manifestSha256 = sha256(jsonBytes(manifest));
            byte[] payload = job.format() == ExportFormat.JSON
                ? jsonEnvelope(job, manifest, rows)
                : csv(job, rows);
            return new EncodedExport(payload, manifestSha256);
        }).subscribeOn(Schedulers.boundedElastic());
    }

    private ObjectNode manifest(ExportJob job, int rowCount) {
        ObjectNode manifest = mapper.createObjectNode();
        manifest.put("contractVersion", EXPORT_CONTRACT_VERSION);
        manifest.put("projectId", job.projectId().toString());
        manifest.put("datasetId", job.datasetId().toString());
        manifest.put("resolvedRevision", job.resolvedRevision());
        manifest.put("queryFingerprint", job.queryFingerprint());
        manifest.put("format", job.format().name());
        manifest.put("oracleProfile", job.oracleProfile().name());
        manifest.put("rowCount", rowCount);
        manifest.put("createdAt", job.createdAt().toString());
        return manifest;
    }

    private byte[] jsonEnvelope(
        ExportJob job,
        ObjectNode manifest,
        List<ItemRevision> rows
    ) {
        ObjectNode envelope = mapper.createObjectNode();
        envelope.put("contractVersion", EXPORT_CONTRACT_VERSION);
        envelope.set("manifest", manifest);
        ArrayNode items = envelope.putArray("items");
        rows.forEach(row -> items.add(item(row, job.oracleProfile())));
        return jsonBytes(envelope);
    }

    private byte[] csv(ExportJob job, List<ItemRevision> rows) {
        List<String> headers = job.oracleProfile() == OracleProfile.PRIVILEGED
            ? PRIVILEGED_CSV_HEADER
            : REDACTED_CSV_HEADER;
        try (ByteArrayOutputStream output = new ByteArrayOutputStream();
             OutputStreamWriter writer = new OutputStreamWriter(
                 output,
                 StandardCharsets.UTF_8
             );
             CSVPrinter printer = new CSVPrinter(
                 writer,
                 CSVFormat.DEFAULT.builder()
                     .setHeader(headers.toArray(String[]::new))
                     .setRecordSeparator("\r\n")
                     .build()
             )) {
            for (ItemRevision row : rows) {
                printer.printRecord(csvRow(row, job.oracleProfile()));
            }
            printer.flush();
            return output.toByteArray();
        } catch (IOException error) {
            throw new IllegalStateException(
                "PUSH_DATASET_EXPORT_SERIALIZATION_FAILED",
                error
            );
        }
    }

    private List<String> csvRow(
        ItemRevision source,
        OracleProfile oracleProfile
    ) {
        List<String> values = new ArrayList<>();
        values.add(source.itemId().toString());
        values.add(source.itemVersionId().toString());
        values.add(Long.toString(source.resolvedRevision()));
        values.add(source.itemKey());
        values.add(jsonText(source.inputPayload()));
        if (oracleProfile == OracleProfile.PRIVILEGED) {
            values.add(jsonText(source.oraclePayload()));
        }
        values.add(jsonText(mapper.valueToTree(slices(source.metadata()))));
        if (oracleProfile == OracleProfile.PRIVILEGED) {
            values.add(source.labelStatus());
            values.add(source.reviewState());
            values.add(source.adjudicationState());
        }
        values.add(source.lifecycle());
        values.add(source.sourceType());
        values.add(source.createdAt().toString());
        return values.stream().map(spreadsheet::sanitize).toList();
    }

    private ObjectNode item(ItemRevision source, OracleProfile oracleProfile) {
        ObjectNode result = mapper.createObjectNode();
        result.put("itemId", source.itemId().toString());
        result.put("itemVersionId", source.itemVersionId().toString());
        result.put("revision", source.resolvedRevision());
        result.put("itemKey", source.itemKey());
        result.set("input", source.inputPayload().deepCopy());
        ArrayNode slices = result.putArray("slices");
        slices(source.metadata()).forEach(slices::add);
        if (oracleProfile == OracleProfile.PRIVILEGED) {
            result.set("oracle", source.oraclePayload().deepCopy());
            result.put("labelStatus", source.labelStatus());
            result.put("reviewState", source.reviewState());
            result.put("adjudicationState", source.adjudicationState());
        }
        result.put("lifecycle", source.lifecycle());
        result.put("sourceType", source.sourceType());
        result.put("updatedAt", source.createdAt().toString());
        return result;
    }

    private ObjectNode querySpec(
        PushDatasetItemsQuery query,
        long resolvedRevision
    ) {
        ObjectNode result = mapper.createObjectNode();
        result.put("contractVersion", "push-dataset-items-query-v1");
        result.put("resolvedRevision", resolvedRevision);
        if (query.search() != null) {
            result.put("search", query.search());
        }
        enumValues(result, "lifecycleStatuses", query.lifecycleStatuses());
        enumValues(result, "labelStatuses", query.labelStatuses());
        enumValues(result, "expectedVerdicts", query.expectedVerdicts());
        stringValues(result, "evaluatorCodes", query.evaluatorCodes());
        stringValues(result, "slices", query.slices());
        enumValues(result, "sourceTypes", query.sourceTypes());
        if (query.updatedFrom() != null) {
            result.put("updatedFrom", query.updatedFrom().toString());
        }
        if (query.updatedTo() != null) {
            result.put("updatedTo", query.updatedTo().toString());
        }
        result.put("sortField", query.sortField().name());
        result.put("sortDirection", query.sortDirection().name());
        ObjectNode selection = result.putObject("selection");
        selection.put("mode", query.selection().mode().name());
        uuidValues(
            selection,
            "includedIds",
            query.selection().includedIds()
        );
        uuidValues(
            selection,
            "excludedIds",
            query.selection().excludedIds()
        );
        return result;
    }

    private PushDatasetItemsQuery queryFromJob(ExportJob job) {
        JsonNode raw = job.querySpec();
        if (raw == null || !raw.isObject()
            || !"push-dataset-items-query-v1".equals(
            raw.path("contractVersion").asText()
        )
            || raw.path("resolvedRevision").asLong(-1)
            != job.resolvedRevision()) {
            throw workerFailure(
                "PUSH_DATASET_EXPORT_QUERY_SPEC_INVALID",
                false
            );
        }
        Map<String, List<String>> parameters = new LinkedHashMap<>();
        parameters.put(
            "revision",
            List.of(Long.toString(job.resolvedRevision()))
        );
        copyOptionalScalar(raw, parameters, "search");
        copyArray(raw, parameters, "lifecycleStatuses");
        copyArray(raw, parameters, "labelStatuses");
        copyArray(raw, parameters, "expectedVerdicts");
        copyArray(raw, parameters, "evaluatorCodes");
        copyArray(raw, parameters, "slices");
        copyArray(raw, parameters, "sourceTypes");
        copyOptionalScalar(raw, parameters, "updatedFrom");
        copyOptionalScalar(raw, parameters, "updatedTo");
        copyRequiredScalar(raw, parameters, "sortField");
        copyRequiredScalar(raw, parameters, "sortDirection");

        JsonNode selection = raw.get("selection");
        if (selection == null || !selection.isObject()) {
            throw workerFailure(
                "PUSH_DATASET_EXPORT_QUERY_SPEC_INVALID",
                false
            );
        }
        copyRequiredScalar(selection, parameters, "mode", "selectionMode");
        copyArray(selection, parameters, "includedIds");
        copyArray(selection, parameters, "excludedIds");

        PushDatasetItemsQuery query;
        try {
            query = new PushDatasetItemsQueryParser().parse(
                job.projectId(),
                job.datasetId(),
                parameters
            ).withoutPagination();
        } catch (RuntimeException error) {
            throw workerFailure(
                "PUSH_DATASET_EXPORT_QUERY_SPEC_INVALID",
                false
            );
        }
        if (!job.queryFingerprint().equals(
            query.fingerprint(job.resolvedRevision())
        )
            || job.oracleProfile() == OracleProfile.REDACTED
            && hasDerivedSideChannel(query)) {
            throw workerFailure(
                "PUSH_DATASET_EXPORT_QUERY_FINGERPRINT_INVALID",
                false
            );
        }
        return query;
    }

    private static void copyOptionalScalar(
        JsonNode source,
        Map<String, List<String>> target,
        String name
    ) {
        JsonNode value = source.get(name);
        if (value == null || value.isNull()) {
            return;
        }
        if (!value.isTextual()) {
            throw workerFailure(
                "PUSH_DATASET_EXPORT_QUERY_SPEC_INVALID",
                false
            );
        }
        target.put(name, List.of(value.textValue()));
    }

    private static void copyRequiredScalar(
        JsonNode source,
        Map<String, List<String>> target,
        String name
    ) {
        copyRequiredScalar(source, target, name, name);
    }

    private static void copyRequiredScalar(
        JsonNode source,
        Map<String, List<String>> target,
        String sourceName,
        String targetName
    ) {
        JsonNode value = source.get(sourceName);
        if (value == null || !value.isTextual()
            || value.textValue().isBlank()) {
            throw workerFailure(
                "PUSH_DATASET_EXPORT_QUERY_SPEC_INVALID",
                false
            );
        }
        target.put(targetName, List.of(value.textValue()));
    }

    private static void copyArray(
        JsonNode source,
        Map<String, List<String>> target,
        String name
    ) {
        JsonNode values = source.get(name);
        if (values == null || !values.isArray()) {
            throw workerFailure(
                "PUSH_DATASET_EXPORT_QUERY_SPEC_INVALID",
                false
            );
        }
        List<String> copied = new ArrayList<>();
        for (JsonNode value : values) {
            if (!value.isTextual() || value.textValue().isBlank()) {
                throw workerFailure(
                    "PUSH_DATASET_EXPORT_QUERY_SPEC_INVALID",
                    false
                );
            }
            copied.add(value.textValue());
        }
        if (!copied.isEmpty()) {
            target.put(name, List.copyOf(copied));
        }
    }

    private Mono<Void> requireOracleProfile(OracleProfile profile) {
        return profile == OracleProfile.PRIVILEGED
            ? permissions.require(PUSH_QUALITY_ORACLE_READ)
            : Mono.empty();
    }

    private Mono<Void> authorizeDownload(ExportJob job) {
        return job.oracleProfile() == OracleProfile.PRIVILEGED
            ? permissions.require(PUSH_QUALITY_ORACLE_READ)
            : Mono.empty();
    }

    private Mono<Void> verifyDownloadable(ExportJob job) {
        if (!job.retentionExpiresAt().isAfter(clock.instant())) {
            return Mono.error(failure(
                GONE,
                "PUSH_DATASET_EXPORT_EXPIRED"
            ));
        }
        if (job.status() != ExportStatus.COMPLETED) {
            return Mono.error(failure(
                CONFLICT,
                "PUSH_DATASET_EXPORT_NOT_READY"
            ));
        }
        return Mono.empty();
    }

    private Mono<Void> verifyArtifact(ExportJob job, byte[] payload) {
        if (job.artifactSha256() == null
            || job.artifactSizeBytes() == null
            || payload.length != job.artifactSizeBytes()
            || !job.artifactSha256().equals(sha256(payload))) {
            return Mono.error(failure(
                SERVICE_UNAVAILABLE,
                "PUSH_DATASET_EXPORT_ARTIFACT_INTEGRITY_FAILED"
            ));
        }
        return Mono.empty();
    }

    private Mono<PushActor> authorizeRead(UUID projectId) {
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_DATASET_READ)
                .thenReturn(identity));
    }

    private Mono<DatasetRevision> resolve(PushDatasetItemsQuery query) {
        Mono<DatasetRevision> resolved = query.revision() == null
            ? reads.findLatest(query.projectId(), query.datasetId())
            : reads.findAsOf(
            query.projectId(),
            query.datasetId(),
            query.revision()
        );
        return resolved.switchIfEmpty(datasetNotFound());
    }

    private static boolean hasDerivedSideChannel(PushDatasetItemsQuery query) {
        return !query.labelStatuses().isEmpty()
            || !query.expectedVerdicts().isEmpty()
            || !query.evaluatorCodes().isEmpty()
            || query.sortField() == SortField.LABEL_STATUS
            || query.sortField() == SortField.EXPECTED_VERDICT;
    }

    private static List<String> slices(JsonNode metadata) {
        if (metadata == null || !metadata.path("slices").isArray()) {
            return List.of();
        }
        Set<String> result = new java.util.LinkedHashSet<>();
        for (JsonNode candidate : metadata.path("slices")) {
            if (candidate.isTextual()
                && SLICE_CODE.matcher(candidate.textValue()).matches()) {
                result.add(candidate.textValue());
            }
            if (result.size() == MAX_RETURNED_SLICES) {
                break;
            }
        }
        return List.copyOf(result);
    }

    private void enumValues(
        ObjectNode target,
        String name,
        Set<? extends Enum<?>> values
    ) {
        ArrayNode targetValues = target.putArray(name);
        values.stream()
            .map(Enum::name)
            .sorted()
            .forEach(targetValues::add);
    }

    private static void stringValues(
        ObjectNode target,
        String name,
        Set<String> values
    ) {
        ArrayNode targetValues = target.putArray(name);
        values.stream().sorted().forEach(targetValues::add);
    }

    private static void uuidValues(
        ObjectNode target,
        String name,
        Set<UUID> values
    ) {
        ArrayNode targetValues = target.putArray(name);
        values.stream()
            .map(UUID::toString)
            .sorted()
            .forEach(targetValues::add);
    }

    private final class AsyncEncoding implements AutoCloseable {

        private final ExportJob job;
        private final long expectedCount;
        private final BoundedExportOutput output;
        private final JsonGenerator json;
        private final CSVPrinter csv;
        private long rowCount;
        private boolean finished;

        private AsyncEncoding(ExportJob job, long expectedCount) {
            this.job = Objects.requireNonNull(job, "job");
            this.expectedCount = expectedCount;
            this.output = new BoundedExportOutput(
                MAX_ASYNCHRONOUS_EXPORT_BYTES
            );
            try {
                if (job.format() == ExportFormat.JSON) {
                    this.json = mapper.getFactory().createGenerator(output);
                    this.csv = null;
                    json.writeStartObject();
                    json.writeStringField(
                        "contractVersion",
                        EXPORT_CONTRACT_VERSION
                    );
                    json.writeFieldName("manifest");
                    mapper.writeTree(
                        json,
                        manifest(job, Math.toIntExact(expectedCount))
                    );
                    json.writeArrayFieldStart("items");
                } else {
                    this.json = null;
                    this.csv = new CSVPrinter(
                        new OutputStreamWriter(
                            output,
                            StandardCharsets.UTF_8
                        ),
                        CSVFormat.DEFAULT.builder()
                            .setHeader(csvHeaders(job).toArray(String[]::new))
                            .setRecordSeparator("\r\n")
                            .build()
                    );
                }
            } catch (IOException error) {
                close();
                throw workerFailure(
                    "PUSH_DATASET_EXPORT_SERIALIZATION_FAILED",
                    false
                );
            }
        }

        private void write(ItemRevision row) {
            if (finished) {
                throw workerFailure(
                    "PUSH_DATASET_EXPORT_SERIALIZATION_FAILED",
                    false
                );
            }
            try {
                if (json != null) {
                    mapper.writeTree(json, item(row, job.oracleProfile()));
                } else {
                    csv.printRecord(csvRow(row, job.oracleProfile()));
                }
                rowCount = Math.addExact(rowCount, 1);
            } catch (IOException | ArithmeticException error) {
                throw workerFailure(
                    "PUSH_DATASET_EXPORT_SERIALIZATION_FAILED",
                    false
                );
            }
        }

        private WorkerEncodedExport finish() {
            if (finished || rowCount != expectedCount) {
                throw workerFailure(
                    "PUSH_DATASET_EXPORT_SELECTION_CHANGED",
                    false
                );
            }
            try {
                if (json != null) {
                    json.writeEndArray();
                    json.writeEndObject();
                    json.flush();
                } else {
                    csv.flush();
                }
                finished = true;
                byte[] payload = output.take();
                return new WorkerEncodedExport(
                    payload,
                    sha256(jsonBytes(
                        manifest(job, Math.toIntExact(rowCount))
                    )),
                    Math.toIntExact(rowCount)
                );
            } catch (IOException | ArithmeticException error) {
                throw workerFailure(
                    "PUSH_DATASET_EXPORT_SERIALIZATION_FAILED",
                    false
                );
            }
        }

        @Override
        public void close() {
            try {
                if (json != null) {
                    json.close();
                }
                if (csv != null) {
                    csv.close();
                }
            } catch (IOException ignored) {
                // The primary processor result remains authoritative.
            } finally {
                output.erase();
            }
        }
    }

    private static List<String> csvHeaders(ExportJob job) {
        return job.oracleProfile() == OracleProfile.PRIVILEGED
            ? PRIVILEGED_CSV_HEADER
            : REDACTED_CSV_HEADER;
    }

    private static final class BoundedExportOutput extends OutputStream {

        private final ByteArrayOutputStream delegate =
            new ByteArrayOutputStream();
        private final int maximumBytes;

        private BoundedExportOutput(int maximumBytes) {
            this.maximumBytes = maximumBytes;
        }

        @Override
        public void write(int value) {
            requireCapacity(1);
            delegate.write(value);
        }

        @Override
        public void write(byte[] value, int offset, int length) {
            Objects.requireNonNull(value, "value");
            if (offset < 0 || length < 0
                || offset > value.length - length) {
                throw new IndexOutOfBoundsException(
                    "PUSH_DATASET_EXPORT_BUFFER_RANGE_INVALID"
                );
            }
            requireCapacity(length);
            delegate.write(value, offset, length);
        }

        @Override
        public void close() {
            // The enclosing encoder owns the buffer until it commits or aborts.
        }

        private byte[] take() {
            return delegate.toByteArray();
        }

        private void erase() {
            delegate.reset();
        }

        private void requireCapacity(int additionalBytes) {
            if (additionalBytes < 0
                || delegate.size() > maximumBytes - additionalBytes) {
                throw workerFailure(
                    "PUSH_DATASET_EXPORT_ARTIFACT_LIMIT_EXCEEDED",
                    false
                );
            }
        }
    }

    private byte[] jsonBytes(JsonNode value) {
        try {
            return mapper.writeValueAsBytes(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException(
                "PUSH_DATASET_EXPORT_SERIALIZATION_FAILED",
                error
            );
        }
    }

    private String jsonText(JsonNode value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException(
                "PUSH_DATASET_EXPORT_SERIALIZATION_FAILED",
                error
            );
        }
    }

    private static String requestFingerprint(
        PushDatasetItemsQuery query,
        long revision,
        ExportFormat format,
        OracleProfile oracleProfile
    ) {
        return sha256(
            EXPORT_CONTRACT_VERSION + "\n"
                + query.datasetId() + "\n"
                + revision + "\n"
                + query.fingerprint(revision) + "\n"
                + format.name() + "\n"
                + oracleProfile.name()
        );
    }

    private static String idempotencyKey(String value) {
        if (value == null || value.isBlank()
            || value.length() > MAX_IDEMPOTENCY_KEY_LENGTH
            || value.chars().anyMatch(Character::isISOControl)) {
            throw failure(
                BAD_REQUEST,
                "PUSH_DATASET_EXPORT_IDEMPOTENCY_KEY_INVALID"
            );
        }
        return value;
    }

    private static String actor(PushActor identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) {
            return identity.userId().trim();
        }
        if (identity.username().orElse(null) != null && !identity.username().orElse(null).isBlank()) {
            return identity.username().orElse(null).trim();
        }
        throw failure(UNAUTHORIZED, "AUTHENTICATED_ACTOR_REQUIRED");
    }

    private static String sha256(String value) {
        return sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value)
            );
        } catch (Exception error) {
            throw failure(
                SERVICE_UNAVAILABLE,
                "PUSH_DATASET_EXPORT_HASH_UNAVAILABLE"
            );
        }
    }

    private static void requireCoordinates(
        UUID projectId,
        UUID datasetId,
        UUID exportJobId
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(datasetId, "datasetId");
        Objects.requireNonNull(exportJobId, "exportJobId");
    }

    private static <T> Mono<T> datasetNotFound() {
        return Mono.error(failure(NOT_FOUND, "PUSH_DATASET_NOT_FOUND"));
    }

    private static <T> Mono<T> exportNotFound() {
        return Mono.error(failure(NOT_FOUND, "PUSH_DATASET_EXPORT_NOT_FOUND"));
    }

    private static PushQualityFailure failure(
        PushQualityFailure.FailureKind kind,
        String code
    ) {
        return new PushQualityFailure(kind, code);
    }

    private static PushExportFailure workerFailure(
        String code,
        boolean retryable
    ) {
        return new PushExportFailure(
            code,
            retryable,
            "Dataset export worker processing failed"
        );
    }

    public record RequestedExport(ExportJob job, boolean newlyCreated) {
        public RequestedExport {
            Objects.requireNonNull(job, "job");
        }
    }

    public record Download(ExportJob job, byte[] payload) {
        public Download {
            Objects.requireNonNull(job, "job");
            payload = Objects.requireNonNull(payload, "payload").clone();
        }

        @Override
        public byte[] payload() {
            return payload.clone();
        }
    }

    private record EncodedExport(byte[] payload, String manifestSha256) {
        private EncodedExport {
            payload = payload.clone();
        }

        @Override
        public byte[] payload() {
            return payload.clone();
        }
    }

    record WorkerEncodedExport(
        byte[] payload,
        String manifestSha256,
        int rowCount
    ) {
        WorkerEncodedExport {
            Objects.requireNonNull(payload, "payload");
            if (payload.length < 1 || rowCount < 0) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_EXPORT_WORKER_PAYLOAD_INVALID"
                );
            }
            if (manifestSha256 == null
                || !manifestSha256.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_EXPORT_WORKER_MANIFEST_INVALID"
                );
            }
        }
    }
}
