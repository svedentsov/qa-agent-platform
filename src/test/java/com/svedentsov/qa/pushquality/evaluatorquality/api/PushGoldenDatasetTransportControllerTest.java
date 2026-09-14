package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetTransportService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.bind.annotation.PostMapping;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushGoldenDatasetTransportControllerTest {

    private static final int TARGET_COUNT = 60;

    private static final UUID PROJECT = UUID.fromString(
        "76970000-0000-4000-8000-000000000001"
    );
    private static final UUID PROGRAM = UUID.fromString(
        "76970000-0000-4000-8000-000000000002"
    );
    private static final Instant NOW = Instant.parse(
        "2026-09-06T02:00:00Z"
    );

    @Test
    void mapsEveryAddressedJsonFileWithoutCreatingACommonCorpus()
        throws Exception {
        PushGoldenDatasetTransportService transport = mock(
            PushGoldenDatasetTransportService.class
        );
        PushEvaluatorQualityCapabilitiesService capabilities = mock(
            PushEvaluatorQualityCapabilitiesService.class
        );
        when(capabilities.requireCommandsEnabled(PROJECT))
            .thenReturn(Mono.empty());
        List<PushGoldenDatasetTransportController
            .GoldenDatasetTransportEntryV1> entries = new ArrayList<>();
        List<PushGoldenDatasetTransportController
            .GoldenDatasetTransportFileV1> files = new ArrayList<>();
        List<PushGoldenDatasetTransportService.TransportEntryResult>
            results = new ArrayList<>();
        for (int index = 1; index <= TARGET_COUNT; index++) {
            UUID datasetId = UUID.nameUUIDFromBytes(
                ("dataset:" + index).getBytes(StandardCharsets.UTF_8)
            );
            String code = "TOV_TRANSPORT_CHECK_" + index;
            String filename = code + ".csv";
            byte[] content = ("file-" + index)
                .getBytes(StandardCharsets.UTF_8);
            entries.add(new PushGoldenDatasetTransportController
                .GoldenDatasetTransportEntryV1(
                    datasetId, code, 2, filename, "a".repeat(64), NOW
                ));
            files.add(new PushGoldenDatasetTransportController
                .GoldenDatasetTransportFileV1(
                    filename,
                    Base64.getEncoder().encodeToString(content)
                ));
            results.add(new PushGoldenDatasetTransportService
                .TransportEntryResult(
                    datasetId, code, filename, "a".repeat(64),
                    "IMPORTED", UUID.randomUUID(), 120,
                    "b".repeat(64), 3, null, false
                ));
        }
        var applicationResult = result(results);
        when(transport.importEnvelope(
            eq(PROJECT), eq(PROGRAM),
            eq(PushGoldenDatasetTransportService.MANIFEST_VERSION),
            any(), any(), eq("golden-transport-envelope-key-0001"),
            eq(null)
        )).thenReturn(Mono.just(applicationResult));
        var controller = controller(transport, capabilities);
        var request = new PushGoldenDatasetTransportController
            .GoldenDatasetTransportRequestV1(
                PushGoldenDatasetTransportService.MANIFEST_VERSION,
                entries, files
            );

        var response = controller.importEnvelope(
            PROJECT, PROGRAM, "golden-transport-envelope-key-0001", null,
            json(request)
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getCacheControl())
            .isEqualTo("no-store");
        assertThat(response.getHeaders().getETag())
            .isEqualTo("\"" + "c".repeat(64) + "\"");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().entryCount())
            .isEqualTo(TARGET_COUNT);
        assertThat(response.getBody().importedCount())
            .isEqualTo(TARGET_COUNT);
        assertThat(response.getBody().entries()).hasSize(TARGET_COUNT)
            .allSatisfy(entry -> {
                assertThat(entry.status()).isEqualTo("IMPORTED");
                assertThat(entry.toString()).doesNotContain("oracle");
            });

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<PushGoldenDatasetTransportService
            .TransportManifestEntry>> manifestCaptor =
            ArgumentCaptor.forClass(List.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<PushGoldenDatasetTransportService.TransportFile>>
            fileCaptor = ArgumentCaptor.forClass(List.class);
        verify(transport).importEnvelope(
            eq(PROJECT), eq(PROGRAM),
            eq(PushGoldenDatasetTransportService.MANIFEST_VERSION),
            manifestCaptor.capture(), fileCaptor.capture(),
            eq("golden-transport-envelope-key-0001"), eq(null)
        );
        assertThat(manifestCaptor.getValue()).hasSize(TARGET_COUNT);
        assertThat(fileCaptor.getValue()).hasSize(TARGET_COUNT);
        assertThat(fileCaptor.getValue())
            .zipSatisfy(manifestCaptor.getValue(), (file, entry) ->
                assertThat(file.filename()).isEqualTo(entry.filename())
            );
        assertThat(fileCaptor.getValue().getFirst().content())
            .isEqualTo("file-1".getBytes(StandardCharsets.UTF_8));
        verify(capabilities).requireCommandsEnabled(PROJECT);
    }

    @Test
    void bindsJsonEnvelopeAndRepeatedInMemoryContentsOverHttp()
        throws Exception {
        PushGoldenDatasetTransportService transport = mock(
            PushGoldenDatasetTransportService.class
        );
        PushEvaluatorQualityCapabilitiesService capabilities = mock(
            PushEvaluatorQualityCapabilitiesService.class
        );
        when(capabilities.requireCommandsEnabled(PROJECT))
            .thenReturn(Mono.empty());
        List<PushGoldenDatasetTransportController
            .GoldenDatasetTransportEntryV1> entries = new ArrayList<>();
        List<PushGoldenDatasetTransportController
            .GoldenDatasetTransportFileV1> files = new ArrayList<>();
        List<PushGoldenDatasetTransportService.TransportEntryResult>
            results = new ArrayList<>();
        for (int index = 1; index <= 2; index++) {
            UUID datasetId = UUID.nameUUIDFromBytes(
                ("json-dataset:" + index).getBytes(StandardCharsets.UTF_8)
            );
            String code = "TOV_JSON_CHECK_" + index;
            String filename = code + ".csv";
            byte[] content = ("id,push_title,push_text\n" + index
                + ",Title,Body\n").getBytes(StandardCharsets.UTF_8);
            entries.add(new PushGoldenDatasetTransportController
                .GoldenDatasetTransportEntryV1(
                    datasetId, code, 2, filename,
                    Integer.toHexString(index).repeat(64), NOW
                ));
            files.add(new PushGoldenDatasetTransportController
                .GoldenDatasetTransportFileV1(
                    filename,
                    Base64.getEncoder().encodeToString(content)
                ));
            results.add(new PushGoldenDatasetTransportService
                .TransportEntryResult(
                    datasetId, code, filename,
                    Integer.toHexString(index).repeat(64),
                    "IMPORTED", UUID.randomUUID(), 120,
                    "b".repeat(64), 3, null, false
                ));
        }
        when(transport.importEnvelope(
            eq(PROJECT), eq(PROGRAM),
            eq(PushGoldenDatasetTransportService.MANIFEST_VERSION),
            any(), any(), eq("golden-transport-envelope-key-0002"),
            eq(null)
        )).thenReturn(Mono.just(result(results)));
        WebTestClient client = WebTestClient.bindToController(
            controller(transport, capabilities)
        ).build();
        var request = new PushGoldenDatasetTransportController
            .GoldenDatasetTransportRequestV1(
                PushGoldenDatasetTransportService.MANIFEST_VERSION,
                entries, files
            );

        client.post()
            .uri("/api/v1/projects/{projectId}/push-quality/"
                    + "golden-programs/{programId}/dataset-import-envelope",
                PROJECT, PROGRAM)
            .contentType(MediaType.APPLICATION_JSON)
            .header(
                "Idempotency-Key", "golden-transport-envelope-key-0002"
            )
            .bodyValue(new ObjectMapper().findAndRegisterModules().writeValueAsBytes(request))
            .exchange()
            .expectStatus().isOk()
            .expectHeader().valueEquals("Cache-Control", "no-store")
            .expectHeader().valueEquals(
                "ETag", "\"" + "c".repeat(64) + "\""
            )
            .expectBody()
            .jsonPath("$.entryCount").isEqualTo(2)
            .jsonPath("$.entries.length()").isEqualTo(2)
            .jsonPath("$.entries[0].status").isEqualTo("IMPORTED");

        verify(transport).importEnvelope(
            eq(PROJECT), eq(PROGRAM),
            eq(PushGoldenDatasetTransportService.MANIFEST_VERSION),
            any(), any(),
            eq("golden-transport-envelope-key-0002"), eq(null)
        );
    }

    @Test
    void doesNotExposeMultipartFilePartAndRejectsMultipartRoute() {
        var method = java.util.Arrays.stream(
            PushGoldenDatasetTransportController.class.getDeclaredMethods()
        ).filter(candidate -> candidate.getName().equals("importEnvelope"))
            .findFirst()
            .orElseThrow();
        assertThat(method.getParameterTypes())
            .noneMatch(type -> type.getName()
                .equals("org.springframework.http.codec.multipart.FilePart"));
        PostMapping mapping = method.getAnnotation(PostMapping.class);
        assertThat(mapping.consumes())
            .containsExactly(MediaType.APPLICATION_JSON_VALUE);

        PushGoldenDatasetTransportService transport = mock(
            PushGoldenDatasetTransportService.class
        );
        PushEvaluatorQualityCapabilitiesService capabilities = mock(
            PushEvaluatorQualityCapabilitiesService.class
        );
        WebTestClient client = WebTestClient.bindToController(
            controller(transport, capabilities)
        ).build();

        client.post()
            .uri("/api/v1/projects/{projectId}/push-quality/"
                    + "golden-programs/{programId}/dataset-import-envelope",
                PROJECT, PROGRAM)
            .contentType(MediaType.MULTIPART_FORM_DATA)
            .header("Idempotency-Key", "golden-transport-envelope-key-0003")
            .bodyValue("multipart is no longer accepted")
            .exchange()
            .expectStatus().isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);

        verify(transport, never()).importEnvelope(
            any(), any(), any(), any(), any(), any(), any()
        );
    }

    @Test
    void rejectsMalformedJsonBeforeTransport() {
        PushGoldenDatasetTransportService transport = mock(
            PushGoldenDatasetTransportService.class
        );
        PushEvaluatorQualityCapabilitiesService capabilities = mock(
            PushEvaluatorQualityCapabilitiesService.class
        );
        when(capabilities.requireCommandsEnabled(PROJECT))
            .thenReturn(Mono.empty());

        StepVerifier.create(controller(transport, capabilities)
                .importEnvelope(
                    PROJECT, PROGRAM, "golden-transport-envelope-key-0004",
                    null,
                    Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(
                        "not-json".getBytes(StandardCharsets.UTF_8)
                    ))
                ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("GOLDEN_DATASET_TRANSPORT_REQUEST_INVALID");
            })
            .verify();
        verify(transport, never()).importEnvelope(
            any(), any(), any(), any(), any(), any(), any()
        );
    }

    @Test
    void rejectsUnknownNestedFieldBeforeTransport() {
        assertRequestRejected(
            "{\"schemaVersion\":\""
                + PushGoldenDatasetTransportService.MANIFEST_VERSION
                + "\",\"entries\":[],\"files\":[{"
                + "\"filename\":\"payload.csv\","
                + "\"contentBase64\":\"YQ==\","
                + "\"unexpected\":true}]}"
        );
    }

    @Test
    void rejectsUnknownNestedEntryFieldBeforeTransport() {
        assertRequestRejected(
            "{\"schemaVersion\":\""
                + PushGoldenDatasetTransportService.MANIFEST_VERSION
                + "\",\"entries\":[{"
                + "\"goldenDatasetId\":\"76970000-0000-4000-8000-000000000003\","
                + "\"evaluatorCode\":\"TOV_STRICT_CHECK\","
                + "\"expectedRevision\":2,"
                + "\"filename\":\"payload.csv\","
                + "\"artifactSha256\":\""
                + "a".repeat(64)
                + "\",\"sourceCreatedAt\":\"2026-09-06T02:00:00Z\","
                + "\"unexpected\":true}],\"files\":[]}"
        );
    }

    @Test
    void rejectsDuplicateNestedFieldBeforeTransport() {
        assertRequestRejected(
            "{\"schemaVersion\":\""
                + PushGoldenDatasetTransportService.MANIFEST_VERSION
                + "\",\"entries\":[],\"files\":[{"
                + "\"filename\":\"payload.csv\","
                + "\"filename\":\"other.csv\","
                + "\"contentBase64\":\"YQ==\"}]}"
        );
    }

    @Test
    void rejectsTrailingJsonTokenBeforeTransport() {
        assertRequestRejected(validEnvelopeJson() + " {}");
    }

    @Test
    void rejectsScalarCoercionBeforeTransport() {
        assertRequestRejected(
            "{\"schemaVersion\":\""
                + PushGoldenDatasetTransportService.MANIFEST_VERSION
                + "\",\"entries\":[{"
                + "\"goldenDatasetId\":\"76970000-0000-4000-8000-000000000003\","
                + "\"evaluatorCode\":\"TOV_STRICT_CHECK\","
                + "\"expectedRevision\":\"2\","
                + "\"filename\":\"payload.csv\","
                + "\"artifactSha256\":\""
                + "a".repeat(64)
                + "\",\"sourceCreatedAt\":\"2026-09-06T02:00:00Z\"}],"
                + "\"files\":[]}"
        );
    }

    @Test
    void rejectsMissingRequiredNestedOrTopLevelFieldBeforeTransport() {
        assertRequestRejected(
            "{\"schemaVersion\":\""
                + PushGoldenDatasetTransportService.MANIFEST_VERSION
                + "\",\"entries\":[]}"
        );
        assertRequestRejected(
            "{\"schemaVersion\":\""
                + PushGoldenDatasetTransportService.MANIFEST_VERSION
                + "\",\"entries\":[],\"files\":[{"
                + "\"filename\":\"payload.csv\"}]}"
        );
    }

    @Test
    void rejectsInvalidBase64BeforeTransport() {
        PushGoldenDatasetTransportService transport = mock(
            PushGoldenDatasetTransportService.class
        );
        PushEvaluatorQualityCapabilitiesService capabilities = mock(
            PushEvaluatorQualityCapabilitiesService.class
        );
        when(capabilities.requireCommandsEnabled(PROJECT))
            .thenReturn(Mono.empty());

        StepVerifier.create(controller(transport, capabilities)
                .importEnvelope(
                    PROJECT, PROGRAM, "golden-transport-envelope-key-0005",
                    null,
                    rawJson(
                        "{\"schemaVersion\":\""
                            + PushGoldenDatasetTransportService.MANIFEST_VERSION
                            + "\",\"entries\":[],\"files\":[{"
                            + "\"filename\":\"payload.csv\","
                            + "\"contentBase64\":\"not-base64%%%\"}]}"
                    )
                ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("GOLDEN_DATASET_TRANSPORT_FILE_CONTENT_INVALID");
            })
            .verify();
        verify(transport, never()).importEnvelope(
            any(), any(), any(), any(), any(), any(), any()
        );
    }

    private static void assertRequestRejected(String payload) {
        PushGoldenDatasetTransportService transport = mock(
            PushGoldenDatasetTransportService.class
        );
        PushEvaluatorQualityCapabilitiesService capabilities = mock(
            PushEvaluatorQualityCapabilitiesService.class
        );
        when(capabilities.requireCommandsEnabled(PROJECT))
            .thenReturn(Mono.empty());

        StepVerifier.create(controller(transport, capabilities)
                .importEnvelope(
                    PROJECT, PROGRAM, "golden-transport-envelope-key-0006",
                    null, rawJson(payload)
                ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("GOLDEN_DATASET_TRANSPORT_REQUEST_INVALID");
            })
            .verify();
        verify(transport, never()).importEnvelope(
            any(), any(), any(), any(), any(), any(), any()
        );
    }

    private static String validEnvelopeJson() {
        return "{\"schemaVersion\":\""
            + PushGoldenDatasetTransportService.MANIFEST_VERSION
            + "\",\"entries\":[],\"files\":[]}";
    }

    private static PushGoldenDatasetTransportController controller(
        PushGoldenDatasetTransportService transport,
        PushEvaluatorQualityCapabilitiesService capabilities
    ) {
        ObjectMapper globalMapper = new ObjectMapper()
            .findAndRegisterModules()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        return new PushGoldenDatasetTransportController(
            transport, capabilities, globalMapper
        );
    }

    private static Flux<org.springframework.core.io.buffer.DataBuffer> json(
        PushGoldenDatasetTransportController.GoldenDatasetTransportRequestV1
            request
    ) throws Exception {
        return Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(
            new ObjectMapper().findAndRegisterModules().writeValueAsBytes(request)
        ));
    }

    private static Flux<DataBuffer> rawJson(String payload) {
        return Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(
            payload.getBytes(StandardCharsets.UTF_8)
        ));
    }

    private static PushGoldenDatasetTransportService.TransportEnvelopeResult
    result(List<PushGoldenDatasetTransportService.TransportEntryResult> results) {
        return new PushGoldenDatasetTransportService.TransportEnvelopeResult(
            PROJECT, PROGRAM,
            PushGoldenDatasetTransportService.MANIFEST_VERSION,
            "c".repeat(64), results.size(), results.size(), 0,
            results, NOW, false
        );
    }
}
