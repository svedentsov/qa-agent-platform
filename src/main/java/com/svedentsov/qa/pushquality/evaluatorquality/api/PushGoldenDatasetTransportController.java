package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetTransportService;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetTransportService.TransportEnvelopeResult;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetTransportService.TransportEntryResult;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetTransportService.TransportManifestEntry;
import com.svedentsov.qa.shared.exception.PayloadTooLargeException;
import org.springframework.http.CacheControl;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.BAD_REQUEST;

@RestController
@RequestMapping(
    "/api/v1/projects/{projectId}/push-quality/golden-programs/{programId}"
)
public final class PushGoldenDatasetTransportController {

    public static final int MAX_REQUEST_BODY_BYTES = 181_000_000;
    private static final long MAX_ARTIFACT_BASE64_CHARS =
        ((long) PushGoldenDatasetTransportService.MAX_ARTIFACT_BYTES + 2) / 3 * 4;

    private final PushGoldenDatasetTransportService transport;
    private final PushEvaluatorQualityCapabilitiesService capabilities;
    private final ObjectMapper strictRequestMapper;

    public PushGoldenDatasetTransportController(
        PushGoldenDatasetTransportService transport,
        PushEvaluatorQualityCapabilitiesService capabilities,
        ObjectMapper mapper
    ) {
        this.transport = transport;
        this.capabilities = capabilities;
        this.strictRequestMapper = strictMapper(mapper);
    }

    @PostMapping(
        value = "/dataset-import-envelope",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<GoldenDatasetTransportResultV1>> importEnvelope(
        @PathVariable UUID projectId,
        @PathVariable UUID programId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody Flux<DataBuffer> requestBody
    ) {
        return capabilities.requireCommandsEnabled(projectId)
            .then(readRequest(requestBody))
            .flatMap(request -> transport.importEnvelope(
                projectId, programId, request.schemaVersion(),
                request.entries().stream()
                    .map(GoldenDatasetTransportEntryV1::toApplication)
                    .toList(),
                decodeFiles(request.files()),
                idempotencyKey, correlationId
            ))
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(value.envelopeHash())
                .body(GoldenDatasetTransportResultV1.from(value)));
    }

    private Mono<GoldenDatasetTransportRequestV1> readRequest(
        Flux<DataBuffer> requestBody
    ) {
        return DataBufferUtils.join(requestBody, MAX_REQUEST_BODY_BYTES)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_TRANSPORT_REQUEST_REQUIRED"
            )))
            .flatMap(buffer -> {
                try {
                    byte[] bytes = new byte[buffer.readableByteCount()];
                    buffer.read(bytes);
                    GoldenDatasetTransportRequestV1 parsed =
                        strictRequestMapper.readValue(
                            bytes, GoldenDatasetTransportRequestV1.class
                        );
                    if (parsed == null) {
                        return Mono.error(new PushQualityFailure(
                            BAD_REQUEST,
                            "GOLDEN_DATASET_TRANSPORT_REQUEST_INVALID"
                        ));
                    }
                    return Mono.just(parsed);
                } catch (IOException | RuntimeException error) {
                    return Mono.error(new PushQualityFailure(
                        BAD_REQUEST,
                        "GOLDEN_DATASET_TRANSPORT_REQUEST_INVALID"
                    ));
                } finally {
                    DataBufferUtils.release(buffer);
                }
            })
            .onErrorMap(
                DataBufferLimitException.class,
                ignored -> new PayloadTooLargeException(
                    MAX_REQUEST_BODY_BYTES
                )
            );
    }

    private static List<PushGoldenDatasetTransportService.TransportFile>
    decodeFiles(List<GoldenDatasetTransportFileV1> files) {
        List<PushGoldenDatasetTransportService.TransportFile> result =
            new ArrayList<>(files == null ? 0 : files.size());
        long total = 0;
        for (GoldenDatasetTransportFileV1 file : files == null
            ? List.<GoldenDatasetTransportFileV1>of() : files) {
            if (file == null || file.contentBase64() == null
                || file.contentBase64().isBlank()) {
                throw invalid("GOLDEN_DATASET_TRANSPORT_FILE_CONTENT_REQUIRED");
            }
            String encoded = file.contentBase64();
            if (encoded.length() > MAX_ARTIFACT_BASE64_CHARS) {
                throw new PayloadTooLargeException(
                    PushGoldenDatasetTransportService.MAX_ARTIFACT_BYTES
                );
            }
            byte[] content;
            try {
                content = Base64.getDecoder().decode(encoded);
            } catch (IllegalArgumentException error) {
                throw invalid(
                    "GOLDEN_DATASET_TRANSPORT_FILE_CONTENT_INVALID"
                );
            }
            total = Math.addExact(total, content.length);
            if (total > PushGoldenDatasetTransportService.MAX_TRANSPORT_BYTES) {
                throw new PayloadTooLargeException(
                    PushGoldenDatasetTransportService.MAX_TRANSPORT_BYTES
                );
            }
            result.add(new PushGoldenDatasetTransportService.TransportFile(
                file.filename(), content
            ));
        }
        return result;
    }

    private static PushQualityFailure invalid(String code) {
        return new PushQualityFailure(BAD_REQUEST, code);
    }

    private static ObjectMapper strictMapper(ObjectMapper source) {
        return Objects.requireNonNull(source, "mapper")
            .copy()
            .findAndRegisterModules()
            .enable(
                StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature()
            )
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .disable(DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
            .disable(DeserializationFeature.UNWRAP_SINGLE_VALUE_ARRAYS)
            .disable(DeserializationFeature.ACCEPT_EMPTY_STRING_AS_NULL_OBJECT)
            .disable(MapperFeature.ACCEPT_CASE_INSENSITIVE_PROPERTIES)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS);
    }

    public record GoldenDatasetTransportRequestV1(
        @JsonProperty(value = "schemaVersion", required = true)
        String schemaVersion,
        @JsonProperty(value = "entries", required = true)
        List<GoldenDatasetTransportEntryV1> entries,
        @JsonProperty(value = "files", required = true)
        List<GoldenDatasetTransportFileV1> files
    ) {
        public GoldenDatasetTransportRequestV1 {
            schemaVersion = Objects.requireNonNull(schemaVersion,
                "schemaVersion");
            entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
            files = List.copyOf(Objects.requireNonNull(files, "files"));
        }
    }

    public record GoldenDatasetTransportFileV1(
        @JsonProperty(value = "filename", required = true)
        String filename,
        @JsonProperty(value = "contentBase64", required = true)
        String contentBase64
    ) {
        public GoldenDatasetTransportFileV1 {
            filename = Objects.requireNonNull(filename, "filename");
            contentBase64 = Objects.requireNonNull(
                contentBase64, "contentBase64"
            );
        }
    }

    public record GoldenDatasetTransportEntryV1(
        @JsonProperty(value = "goldenDatasetId", required = true)
        UUID goldenDatasetId,
        @JsonProperty(value = "evaluatorCode", required = true)
        String evaluatorCode,
        @JsonProperty(value = "expectedRevision", required = true)
        long expectedRevision,
        @JsonProperty(value = "filename", required = true)
        String filename,
        @JsonProperty(value = "artifactSha256", required = true)
        String artifactSha256,
        @JsonProperty(value = "sourceCreatedAt", required = true)
        Instant sourceCreatedAt
    ) {
        public GoldenDatasetTransportEntryV1 {
            goldenDatasetId = Objects.requireNonNull(
                goldenDatasetId, "goldenDatasetId"
            );
            evaluatorCode = Objects.requireNonNull(
                evaluatorCode, "evaluatorCode"
            );
            filename = Objects.requireNonNull(filename, "filename");
            artifactSha256 = Objects.requireNonNull(
                artifactSha256, "artifactSha256"
            );
            sourceCreatedAt = Objects.requireNonNull(
                sourceCreatedAt, "sourceCreatedAt"
            );
        }

        static TransportManifestEntry toApplication(
            GoldenDatasetTransportEntryV1 value
        ) {
            return new TransportManifestEntry(
                value.goldenDatasetId(), value.evaluatorCode(),
                value.expectedRevision(), value.filename(),
                value.artifactSha256(), value.sourceCreatedAt()
            );
        }
    }

    public record GoldenDatasetTransportEntryResultV1(
        UUID goldenDatasetId,
        String evaluatorCode,
        String filename,
        String artifactSha256,
        String status,
        UUID importId,
        int rowCount,
        String importManifestHash,
        long datasetRevision,
        String errorCode,
        boolean idempotentReplay
    ) {
        static GoldenDatasetTransportEntryResultV1 from(
            TransportEntryResult value
        ) {
            return new GoldenDatasetTransportEntryResultV1(
                value.goldenDatasetId(), value.evaluatorCode(),
                value.filename(), value.artifactSha256(), value.status(),
                value.importId(), value.rowCount(),
                value.importManifestHash(), value.datasetRevision(),
                value.errorCode(), value.idempotentReplay()
            );
        }
    }

    public record GoldenDatasetTransportResultV1(
        UUID projectId,
        UUID programId,
        String manifestVersion,
        String envelopeHash,
        int entryCount,
        int importedCount,
        int failedCount,
        List<GoldenDatasetTransportEntryResultV1> entries,
        Instant processedAt,
        boolean idempotentReplay
    ) {
        public GoldenDatasetTransportResultV1 {
            entries = List.copyOf(entries);
        }

        static GoldenDatasetTransportResultV1 from(
            TransportEnvelopeResult value
        ) {
            return new GoldenDatasetTransportResultV1(
                value.projectId(), value.programId(),
                value.manifestVersion(), value.envelopeHash(),
                value.entryCount(), value.importedCount(),
                value.failedCount(), value.entries().stream()
                    .map(GoldenDatasetTransportEntryResultV1::from)
                    .toList(),
                value.processedAt(), value.idempotentReplay()
            );
        }
    }
}
