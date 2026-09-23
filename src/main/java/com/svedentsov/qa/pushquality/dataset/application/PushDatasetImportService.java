package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetCsvV1Mapper.HeaderMapping;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetCsvV1Mapper.MappedRow;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetCsvV1Mapper.MappingException;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportStagingPort.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.domain.PushCsvContractException;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvTokenRow;
import org.reactivestreams.Publisher;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SynchronousSink;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_CREATE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_READ;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;

/**
 * Streaming CSV staging and full validation for one versioned dataset import.
 *
 * <p>The service does not write items or a dataset revision.  The later
 * commit step is responsible for the one-revision transaction; this boundary
 * only retains bounded PostgreSQL staging facts and a protected safe report.</p>
 */
@Service
public final class PushDatasetImportService {

    public static final String CSV_PARSER_CONTRACT =
        "push-dataset-csv-v1";
    private static final int MAX_SOURCE_BYTES = 10_485_760;
    private static final int CHUNK_BYTES = 64 * 1024;
    private static final int REPORT_SAMPLE_LIMIT = 100;
    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 200;
    private static final Duration RETENTION = Duration.ofHours(24);
    private static final String ROW_VALIDATION_FAILED =
        "PUSH_DATASET_IMPORT_ROW_VALIDATION_FAILED";
    private static final String ARTIFACT_STORAGE_FAILED =
        "PUSH_DATASET_IMPORT_ARTIFACT_STORAGE_FAILED";
    private static final String VALIDATION_RUNTIME_FAILED =
        "PUSH_DATASET_IMPORT_VALIDATION_RUNTIME_FAILED";
    private static final String REPORT_CONTRACT =
        "push-dataset-import-report-v1";

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushDatasetImportStagingPort staging;
    private final PushArtifactStorePort artifacts;
    private final PushCsvParserPort parser;
    private final PushDatasetCsvV1Mapper csvMapper;
    private final ObjectMapper mapper;
    private final Clock clock;

    public PushDatasetImportService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushDatasetImportStagingPort staging,
        PushArtifactStorePort artifacts,
        PushCsvParserPort parser,
        PushDatasetCsvV1Mapper csvMapper,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.staging = Objects.requireNonNull(staging, "staging");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.parser = Objects.requireNonNull(parser, "parser");
        this.csvMapper = Objects.requireNonNull(csvMapper, "csvMapper");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<ImportJob> stage(
        UUID projectId,
        UUID datasetId,
        String ifMatch,
        String idempotencyKey,
        Publisher<DataBuffer> source
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(datasetId, "datasetId");
        Objects.requireNonNull(source, "source");
        long baseRevision = PushDatasetEtag.requireRevision(ifMatch);
        String key = idempotencyKey(idempotencyKey);
        return authorize(projectId, PUSH_QUALITY_DATASET_CREATE)
            .flatMap(identity -> staging.findDatasetContext(projectId, datasetId)
                .switchIfEmpty(datasetNotFound())
                .flatMap(context -> {
                    requireActive(context);
                    if (context.currentRevision() != baseRevision) {
                        return Mono.error(failure(
                            PRECONDITION_FAILED,
                            "PUSH_DATASET_VERSION_STALE"
                        ));
                    }
                    return capture(source).flatMap(body -> {
                        Instant createdAt = clock.instant();
                        UUID importJobId = UUID.randomUUID();
                        NewImportJob job = new NewImportJob(
                            projectId,
                            datasetId,
                            importJobId,
                            baseRevision,
                            sha256(body),
                            body.length,
                            CSV_PARSER_CONTRACT,
                            sha256(
                                datasetId + ":" + baseRevision + ":"
                                    + sha256(body)
                            ),
                            sha256(key),
                            actor(identity),
                            createdAt,
                            createdAt.plus(RETENTION)
                        );
                        return staging.createOrReplay(job)
                            .flatMap(claim -> {
                                if (!claim.requestMatches()) {
                                    return Mono.error(failure(
                                        CONFLICT,
                                        "PUSH_DATASET_IMPORT_IDEMPOTENCY_CONFLICT"
                                    ));
                                }
                                return claim.newlyCreated()
                                    ? stageCreatedJob(context, job, body)
                                    : Mono.just(claim.job());
                            })
                            .doFinally(ignored -> Arrays.fill(body, (byte) 0));
                    });
                }));
    }

    public Mono<ImportJob> findJob(
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    ) {
        return authorize(projectId, PUSH_QUALITY_DATASET_READ)
            .then(staging.findJob(projectId, datasetId, importJobId)
                .switchIfEmpty(importNotFound()));
    }

    public Mono<ProtectedReport> protectedReport(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        int afterRowNumber,
        int limit
    ) {
        if (afterRowNumber < 0 || afterRowNumber > 100_000
            || limit < 1 || limit > REPORT_SAMPLE_LIMIT) {
            return Mono.error(failure(
                BAD_REQUEST,
                "PUSH_DATASET_IMPORT_REPORT_PAGE_INVALID"
            ));
        }
        return authorize(projectId, PUSH_QUALITY_DATASET_READ)
            .then(staging.findJob(projectId, datasetId, importJobId)
                .switchIfEmpty(importNotFound()))
            .flatMap(job -> {
                if (job.failureReportSha256() == null) {
                    return Mono.error(failure(
                        NOT_FOUND,
                        "PUSH_DATASET_IMPORT_REPORT_NOT_FOUND"
                    ));
                }
                return artifacts.readDatasetImportFailureReport(
                        projectId,
                        datasetId,
                        importJobId
                    )
                    .flatMap(payload -> verifyProtectedReport(payload, job))
                    .thenMany(staging.listFailures(
                        projectId,
                        datasetId,
                        importJobId,
                        afterRowNumber,
                        limit
                    ))
                    .collectList()
                    .map(rows -> new ProtectedReport(
                        job,
                        rows,
                        rows.isEmpty()
                            ? null
                            : rows.getLast().sourceRowNumber()
                    ));
            });
    }

    private Mono<ImportJob> stageCreatedJob(
        DatasetContext context,
        NewImportJob job,
        byte[] body
    ) {
        return artifacts.storeDatasetImportStagingSource(
                job.projectId(),
                job.datasetId(),
                job.importJobId(),
                body,
                job.retentionExpiresAt()
            )
            .then(validate(context, job, body))
            .flatMap(result -> result.invalidRowCount() > 0
                ? writeProtectedReport(result)
                : Mono.just(result))
            .onErrorResume(error -> terminalFailure(context, job, error));
    }

    private Mono<ImportJob> validate(
        DatasetContext context,
        NewImportJob job,
        byte[] body
    ) {
        AtomicReference<HeaderMapping> headers = new AtomicReference<>();
        return parser.tokenRows(chunked(body))
            .concatMap(row -> {
                HeaderMapping mapping = headers.get();
                if (mapping == null) {
                    mapping = csvMapper.resolveHeaders(row.headers());
                    headers.set(mapping);
                }
                return csvMapper.map(context, mapping, row)
                    .flatMap(mapped -> staging.stage(stagedRow(job, row, mapped)));
            }, 1)
            .then(staging.invalidateDuplicateItemKeys(
                job.projectId(),
                job.datasetId(),
                job.importJobId()
            ))
            .then(staging.finishValidation(
                job.projectId(),
                job.datasetId(),
                job.importJobId(),
                clock.instant()
            ))
            .switchIfEmpty(Mono.error(failure(
                SERVICE_UNAVAILABLE,
                VALIDATION_RUNTIME_FAILED
            )));
    }

    private StagedRow stagedRow(
        NewImportJob job,
        CsvTokenRow source,
        MappedRow mapped
    ) {
        return new StagedRow(
            job.projectId(),
            job.datasetId(),
            job.importJobId(),
            Math.toIntExact(source.rowNumber()),
            mapped.rawRecord(),
            sha256(jsonBytes(mapped.rawRecord())),
            mapped.itemKey(),
            mapped.valid() ? mapped.canonicalItem().input() : null,
            mapped.valid() ? mapped.canonicalItem().oracle() : null,
            mapped.valid() ? mapped.canonicalItem().inputSha256() : null,
            mapped.valid() ? mapped.canonicalItem().oracleSha256() : null,
            mapped.valid() ? ValidationStatus.VALID : ValidationStatus.INVALID,
            mapped.failureCode(),
            mapped.failurePath(),
            clock.instant()
        );
    }

    private Mono<ImportJob> terminalFailure(
        DatasetContext context,
        NewImportJob job,
        Throwable original
    ) {
        String code = failureCode(original);
        return staging.fail(
                job.projectId(),
                job.datasetId(),
                job.importJobId(),
                code,
                clock.instant()
            )
            .flatMap(this::writeProtectedReport)
            .onErrorResume(ignored -> Mono.empty())
            .then(Mono.error(transportFailure(original)));
    }

    private Mono<ImportJob> writeProtectedReport(ImportJob job) {
        return staging.listFailures(
                job.projectId(),
                job.datasetId(),
                job.importJobId(),
                0,
                REPORT_SAMPLE_LIMIT
            )
            .collectList()
            .map(rows -> reportBytes(job, rows))
            .flatMap(payload -> artifacts.storeDatasetImportFailureReport(
                    job.projectId(),
                    job.datasetId(),
                    job.importJobId(),
                    payload,
                    job.createdAt().plus(RETENTION)
                )
                .then(staging.findJob(
                    job.projectId(),
                    job.datasetId(),
                    job.importJobId()
                )))
            .switchIfEmpty(Mono.error(failure(
                SERVICE_UNAVAILABLE,
                ARTIFACT_STORAGE_FAILED
            )));
    }

    private byte[] reportBytes(ImportJob job, List<FailureRow> rows) {
        ObjectNode report = mapper.createObjectNode();
        report.put("contractVersion", REPORT_CONTRACT);
        report.put("importJobId", job.importJobId().toString());
        report.put("status", job.status());
        report.put("stagedRowCount", job.stagedRowCount());
        report.put("validRowCount", job.validRowCount());
        report.put("invalidRowCount", job.invalidRowCount());
        if (job.failureCode() != null) {
            report.put("failureCode", job.failureCode());
        }
        ArrayNode failures = report.putArray("sampleFailures");
        rows.forEach(row -> {
            ObjectNode failure = failures.addObject();
            failure.put("sourceRowNumber", row.sourceRowNumber());
            failure.put("failureCode", row.failureCode());
            failure.put("failurePath", row.failurePath());
        });
        return jsonBytes(report);
    }

    private Mono<Void> verifyProtectedReport(byte[] payload, ImportJob job) {
        try {
            JsonNode report = mapper.readTree(payload);
            if (report == null || !report.isObject()
                || !REPORT_CONTRACT.equals(
                report.path("contractVersion").asText()
            )
                || !job.importJobId().toString().equals(
                report.path("importJobId").asText()
            )
                || !job.status().equals(report.path("status").asText())
                || report.path("sampleFailures").size() > REPORT_SAMPLE_LIMIT) {
                return Mono.error(failure(
                    SERVICE_UNAVAILABLE,
                    "PUSH_DATASET_IMPORT_REPORT_INTEGRITY_FAILED"
                ));
            }
            return Mono.empty();
        } catch (Exception error) {
            return Mono.error(failure(
                SERVICE_UNAVAILABLE,
                "PUSH_DATASET_IMPORT_REPORT_INTEGRITY_FAILED",
                error
            ));
        }
    }

    private Mono<byte[]> capture(Publisher<DataBuffer> source) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        AtomicInteger size = new AtomicInteger();
        return Flux.from(source)
            .concatMap(buffer -> Mono.fromCallable(() -> {
                try {
                    int readable = buffer.readableByteCount();
                    int total = Math.addExact(size.get(), readable);
                    if (total > MAX_SOURCE_BYTES) {
                        throw failure(
                            PAYLOAD_TOO_LARGE,
                            "PUSH_DATASET_IMPORT_PAYLOAD_TOO_LARGE"
                        );
                    }
                    byte[] chunk = new byte[readable];
                    buffer.read(chunk);
                    output.write(chunk, 0, chunk.length);
                    size.set(total);
                    return total;
                } finally {
                    DataBufferUtils.release(buffer);
                }
            }), 1)
            .doOnDiscard(DataBuffer.class, DataBufferUtils::release)
            .then(Mono.fromSupplier(() -> {
                byte[] body = output.toByteArray();
                if (body.length == 0) {
                    throw failure(
                        UNPROCESSABLE_ENTITY,
                        "PUSH_DATASET_IMPORT_CSV_EMPTY"
                    );
                }
                return body;
            }));
    }

    private static Flux<DataBuffer> chunked(byte[] source) {
        return Flux.generate(
            () -> 0,
            (Integer offset, SynchronousSink<DataBuffer> sink) -> {
                if (offset >= source.length) {
                    sink.complete();
                    return offset;
                }
                int length = Math.min(CHUNK_BYTES, source.length - offset);
                sink.next(DefaultDataBufferFactory.sharedInstance.wrap(
                    Arrays.copyOfRange(source, offset, offset + length)
                ));
                return offset + length;
            }
        );
    }

    private Mono<PushActor> authorize(UUID projectId, String permission) {
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(permission).thenReturn(identity));
    }

    private static void requireActive(DatasetContext context) {
        if (context.lifecycle() != DatasetStatus.ACTIVE) {
            throw failure(CONFLICT, "PUSH_DATASET_LIFECYCLE_CONFLICT");
        }
    }

    private static String idempotencyKey(String value) {
        if (value == null || value.isBlank()
            || value.length() > MAX_IDEMPOTENCY_KEY_LENGTH
            || value.chars().anyMatch(Character::isISOControl)) {
            throw failure(
                BAD_REQUEST,
                "PUSH_DATASET_IMPORT_IDEMPOTENCY_KEY_INVALID"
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

    private static String failureCode(Throwable error) {
        if (error instanceof PushCsvContractException csv) {
            return csv.code();
        }
        if (error instanceof MappingException mapping) {
            return mapping.code();
        }
        if (error instanceof PushQualityFailure failure) {
            return failure.code();
        }
        return VALIDATION_RUNTIME_FAILED;
    }

    private static PushQualityFailure transportFailure(Throwable error) {
        if (error instanceof PushQualityFailure typed) {
            return typed;
        }
        if (error instanceof PushCsvContractException csv) {
            return failure(UNPROCESSABLE_ENTITY, csv.code(), csv);
        }
        if (error instanceof MappingException mapping) {
            return failure(UNPROCESSABLE_ENTITY, mapping.code(), mapping);
        }
        return failure(
            SERVICE_UNAVAILABLE,
            VALIDATION_RUNTIME_FAILED,
            error
        );
    }

    private byte[] jsonBytes(JsonNode value) {
        try {
            return mapper.writeValueAsBytes(value);
        } catch (JsonProcessingException error) {
            throw failure(
                SERVICE_UNAVAILABLE,
                VALIDATION_RUNTIME_FAILED,
                error
            );
        }
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value)
            );
        } catch (Exception error) {
            throw failure(
                SERVICE_UNAVAILABLE,
                "PUSH_DATASET_IMPORT_HASH_UNAVAILABLE",
                error
            );
        }
    }

    private static String sha256(String value) {
        return sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    private static <T> Mono<T> datasetNotFound() {
        return Mono.error(failure(NOT_FOUND, "PUSH_DATASET_NOT_FOUND"));
    }

    private static <T> Mono<T> importNotFound() {
        return Mono.error(failure(
            NOT_FOUND,
            "PUSH_DATASET_IMPORT_NOT_FOUND"
        ));
    }

    private static PushQualityFailure failure(
        PushQualityFailure.FailureKind kind,
        String code
    ) {
        return new PushQualityFailure(kind, code);
    }

    private static PushQualityFailure failure(
        PushQualityFailure.FailureKind kind,
        String code,
        Throwable cause
    ) {
        return new PushQualityFailure(kind, code, cause);
    }

    public record ProtectedReport(
        ImportJob job,
        List<FailureRow> failures,
        Integer nextAfterRowNumber
    ) {
        public ProtectedReport {
            Objects.requireNonNull(job, "job");
            failures = List.copyOf(Objects.requireNonNull(failures, "failures"));
            if (failures.size() > REPORT_SAMPLE_LIMIT) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_IMPORT_REPORT_TOO_LARGE"
                );
            }
        }
    }
}
