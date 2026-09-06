package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorMappingPreviewService;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushEvaluatorMappingPreviewContracts.*;
import static org.mockito.Mockito.*;

class PushEvaluatorMappingPreviewControllerTest {
    private static final UUID PROJECT = UUID.randomUUID(), VERSION_ID = UUID.randomUUID(), PROFILE = UUID.randomUUID(),
        DATASET = UUID.randomUUID(), REVISION = UUID.randomUUID(), ITEM = UUID.randomUUID();
    private static final String CODE = "TOV_POLITE_YOU";
    private static final String PATH = "/api/v1/projects/" + PROJECT + "/push-evaluators/" + CODE
        + "/versions/" + VERSION_ID + "/input-mapping-preview";
    private final PushEvaluatorMappingPreviewService service = mock(PushEvaluatorMappingPreviewService.class);
    private final PreviewRequest request = new PreviewRequest(PROFILE, 7, DATASET, REVISION, List.of(ITEM));
    private WebTestClient client;

    @BeforeEach void setUp() {
        client = WebTestClient.bindToController(new PushEvaluatorMappingPreviewController(service))
            .webFilter(new PushQualityFailureApiMapper()).build();
    }

    @Test void readOnlyPostIsNoStoreAndDoesNotCreateRunOrApproval() {
        var result = new Preview(VERSION, PROJECT, CODE, VERSION_ID, 1,
            new PreviewContext(PROFILE, UUID.randomUUID(), 7, "a".repeat(64), UUID.randomUUID(), "b".repeat(64), "c".repeat(64)),
            new DatasetSelection(DATASET, REVISION, 4, "REGRESSION"), "resolver-v1", "source-v1", MAX_VALUE_CODE_POINTS,
            List.of(new PreviewRow(ITEM, null, null, PreparationState.UNAVAILABLE, "SOURCE_ITEM_UNAVAILABLE",
                InputInvocationState.NOT_EVALUATED, null, List.of(), List.of())), Instant.parse("2026-09-06T12:00:00Z"), false, false);
        when(service.preview(PROJECT, CODE, VERSION_ID, request)).thenReturn(Mono.just(result));
        client.post().uri(PATH).contentType(MediaType.APPLICATION_JSON).bodyValue(request).exchange()
            .expectStatus().isOk().expectHeader().valueEquals(HttpHeaders.CACHE_CONTROL, "no-store")
            .expectBody().jsonPath("$.schemaVersion").isEqualTo(VERSION)
            .jsonPath("$.context.profileVersion").isEqualTo(7)
            .jsonPath("$.dataset.revisionId").isEqualTo(REVISION.toString())
            .jsonPath("$.rows[0].itemId").isEqualTo(ITEM.toString())
            .jsonPath("$.rows[0].inputInvocationState").isEqualTo("NOT_EVALUATED")
            .jsonPath("$.rows[0].ordinal").isEmpty()
            .jsonPath("$.providerCallMade").isEqualTo(false)
            .jsonPath("$.readinessEvidenceCreated").isEqualTo(false);
        verify(service).preview(PROJECT, CODE, VERSION_ID, request);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing-profile", "zero-version", "overflow-version", "missing-revision", "empty-items", "null-item", "too-many-items", "oracle", "inputs"})
    void invalidBodiesAreRejectedBeforeService(String invalid) {
        var body = new java.util.LinkedHashMap<String, Object>();
        body.put("profileId", PROFILE.toString()); body.put("profileVersion", 7);
        body.put("datasetId", DATASET.toString()); body.put("datasetRevisionId", REVISION.toString());
        body.put("itemIds", List.of(ITEM.toString()));
        switch (invalid) {
            case "missing-profile" -> body.remove("profileId");
            case "zero-version" -> body.put("profileVersion", 0);
            case "overflow-version" -> body.put("profileVersion", 2147483648L);
            case "missing-revision" -> body.remove("datasetRevisionId");
            case "empty-items" -> body.put("itemIds", List.of());
            case "null-item" -> body.put("itemIds", java.util.Collections.singletonList(null));
            case "too-many-items" -> body.put("itemIds", java.util.Collections.nCopies(11, ITEM.toString()));
            case "oracle", "inputs" -> body.put(invalid, "UNTRUSTED_OVERRIDE_SENTINEL");
            default -> throw new AssertionError(invalid);
        }
        client.post().uri(PATH).contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange().expectStatus().isBadRequest();
        verifyNoInteractions(service);
    }

    @Test void wrongMethodAndMalformedCoordinatesCannotDispatch() {
        client.get().uri(PATH).exchange().expectStatus().isEqualTo(405);
        client.post().uri(PATH.replace(VERSION_ID.toString(), "not-uuid")).contentType(MediaType.APPLICATION_JSON)
            .bodyValue(request).exchange().expectStatus().isBadRequest();
        verifyNoInteractions(service);
    }

    @Test void permissionMissingSourceAndUnboundVersionRemainDistinctFailures() {
        when(service.preview(PROJECT, CODE, VERSION_ID, request)).thenReturn(Mono.error(new AccessDeniedException("denied")));
        client.post().uri(PATH).contentType(MediaType.APPLICATION_JSON).bodyValue(request).exchange().expectStatus().isForbidden();
        when(service.preview(PROJECT, CODE, VERSION_ID, request)).thenReturn(Mono.error(
            new PushQualityFailure(PushQualityFailure.FailureKind.NOT_FOUND, "EVALUATOR_MAPPING_SOURCE_UNAVAILABLE")));
        client.post().uri(PATH).contentType(MediaType.APPLICATION_JSON).bodyValue(request).exchange().expectStatus().isNotFound();
        when(service.preview(PROJECT, CODE, VERSION_ID, request)).thenReturn(Mono.error(
            new PushQualityFailure(PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY, "VERSION_NOT_BOUND")));
        client.post().uri(PATH).contentType(MediaType.APPLICATION_JSON).bodyValue(request).exchange().expectStatus().isEqualTo(422);
    }
}
