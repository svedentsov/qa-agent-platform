package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.svedentsov.qa.pushquality.application.PushProfileBuilderCompiler;
import com.svedentsov.qa.pushquality.application.PushProfileBuilderService;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.DraftStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.PresetCode;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ValidationState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.codec.json.Jackson2JsonDecoder;
import org.springframework.http.codec.json.Jackson2JsonEncoder;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushProfileBuilderControllerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID FAMILY_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID DRAFT_ID = UUID.fromString(
            "30000000-0000-0000-0000-000000000001"
    );

    private PushProfileBuilderService service;
    private PushProfileBuilderCompiler compiler;
    private ObjectMapper requestMapper;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        service = mock(PushProfileBuilderService.class);
        compiler = new PushProfileBuilderCompiler(new ObjectMapper());
        requestMapper = JsonMapper.builder()
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build()
                .findAndRegisterModules();
        client = WebTestClient.bindToController(
                new PushProfileBuilderController(service)
        ).httpMessageCodecs(configurer -> {
            configurer.defaultCodecs().jackson2JsonDecoder(
                    new Jackson2JsonDecoder(requestMapper)
            );
            configurer.defaultCodecs().jackson2JsonEncoder(
                    new Jackson2JsonEncoder(requestMapper)
            );
        }).build();
    }

    @Test
    void returnsServerOwnedBuilderCatalogWithoutGenericJsonFields() {
        when(service.catalog(PROJECT_ID))
                .thenReturn(Mono.just(compiler.catalog()));

        client.get()
                .uri("/api/v1/projects/{projectId}"
                                + "/push-evaluation-profile-catalog",
                        PROJECT_ID)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )
                .expectBody()
                .jsonPath("$.contractVersion")
                .isEqualTo("push-profile-builder-ui-v1")
                .jsonPath("$.presets.length()").isEqualTo(4)
                .jsonPath("$.checks.length()").isEqualTo(5)
                .jsonPath("$.checks[3].protectedSetting").isEqualTo(true)
                .jsonPath("$.scope.locales[0].label").isEqualTo("Русский");
    }

    @Test
    void routesAnExplicitBoundedFamilyPage() {
        when(service.families(PROJECT_ID, 40, 80))
                .thenReturn(Flux.empty());

        client.get()
                .uri("/api/v1/projects/{projectId}"
                                + "/push-evaluation-profile-families"
                                + "?limit=40&offset=80",
                        PROJECT_ID)
                .exchange()
                .expectStatus().isOk()
                .expectBody().json("[]");

        verify(service).families(PROJECT_ID, 40, 80);
    }

    @Test
    void createsDraftWithLocationAndStrongRevisionEtag() {
        ProfileDraft draft = draft(1, ValidationState.DIRTY);
        when(service.createDraft(
                eq(PROJECT_ID),
                eq(PresetCode.RECOMMENDED),
                isNull(),
                eq("create-profile-request-1")
        )).thenReturn(Mono.just(draft));

        client.post()
                .uri("/api/v1/projects/{projectId}"
                                + "/push-evaluation-profile-drafts",
                        PROJECT_ID)
                .header("Idempotency-Key", "create-profile-request-1")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("presetCode", "RECOMMENDED"))
                .exchange()
                .expectStatus().isCreated()
                .expectHeader().valueEquals(
                        HttpHeaders.LOCATION,
                        "/api/v1/projects/" + PROJECT_ID
                                + "/push-evaluation-profile-drafts/"
                                + DRAFT_ID
                )
                .expectHeader().valueEquals(
                        HttpHeaders.ETAG,
                        "\"push-profile-draft-1\""
                )
                .expectHeader().valueEquals(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )
                .expectBody()
                .jsonPath("$.id").isEqualTo(DRAFT_ID.toString())
                .jsonPath("$.revision").isEqualTo(1)
                .jsonPath("$.form.name")
                .isEqualTo("Новый профиль push-проверки")
                .jsonPath("$.form.decision.weights.CLAIMS")
                .isEqualTo(25);

        verify(service).createDraft(
                PROJECT_ID,
                PresetCode.RECOMMENDED,
                null,
                "create-profile-request-1"
        );
    }

    @Test
    void rejectsUnknownRootFieldEvenWhenApplicationMapperIsPermissive() {
        ObjectNode body = requestMapper.createObjectNode()
                .put("presetCode", "RECOMMENDED")
                .put("safetyEnvelopeVersion", "client-controlled");

        client.post()
                .uri("/api/v1/projects/{projectId}"
                                + "/push-evaluation-profile-drafts",
                        PROJECT_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus().isBadRequest();

        verifyNoInteractions(service);
    }

    @Test
    void updatesTypedFormUsingIfMatch() {
        ProfileDraft updated = draft(2, ValidationState.DIRTY);
        var form = updated.form();
        when(service.updateDraft(
                PROJECT_ID,
                DRAFT_ID,
                "\"push-profile-draft-1\"",
                form
        )).thenReturn(Mono.just(updated));

        client.patch()
                .uri("/api/v1/projects/{projectId}"
                                + "/push-evaluation-profile-drafts/{draftId}",
                        PROJECT_ID,
                        DRAFT_ID)
                .header(HttpHeaders.IF_MATCH, "\"push-profile-draft-1\"")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("form", form))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(
                        HttpHeaders.ETAG,
                        "\"push-profile-draft-2\""
                )
                .expectBody()
                .jsonPath("$.revision").isEqualTo(2)
                .jsonPath("$.validationState").isEqualTo("DIRTY");
    }

    @Test
    void rejectsUnknownNestedProfileFieldBeforeCallingService() {
        ObjectNode form = requestMapper.valueToTree(
                compiler.preset(PresetCode.RECOMMENDED)
        );
        ((ObjectNode) form.get("scope"))
                .put("tenantOverride", "client-controlled");
        ObjectNode body = requestMapper.createObjectNode();
        body.set("form", form);

        client.patch()
                .uri("/api/v1/projects/{projectId}"
                                + "/push-evaluation-profile-drafts/{draftId}",
                        PROJECT_ID,
                        DRAFT_ID)
                .header(HttpHeaders.IF_MATCH, "\"push-profile-draft-1\"")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus().isBadRequest();

        verifyNoInteractions(service);
    }

    @Test
    void abandonsDraftAsAnAuditableTerminalResource() {
        Instant now = Instant.parse("2026-08-02T15:00:00Z");
        ProfileDraft abandoned = new ProfileDraft(
                DRAFT_ID,
                PROJECT_ID,
                FAMILY_ID,
                null,
                DraftStatus.ABANDONED,
                4,
                compiler.preset(PresetCode.RECOMMENDED),
                ValidationState.DIRTY,
                List.of(),
                null,
                "owner-id",
                now,
                "owner-id",
                now
        );
        when(service.abandonDraft(
                PROJECT_ID,
                DRAFT_ID,
                "\"push-profile-draft-3\"",
                "abandon-profile-request-1"
        )).thenReturn(Mono.just(abandoned));

        client.post()
                .uri("/api/v1/projects/{projectId}"
                                + "/push-evaluation-profile-drafts/{draftId}"
                                + "/abandon",
                        PROJECT_ID,
                        DRAFT_ID)
                .header(HttpHeaders.IF_MATCH, "\"push-profile-draft-3\"")
                .header("Idempotency-Key", "abandon-profile-request-1")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(
                        HttpHeaders.ETAG,
                        "\"push-profile-draft-4\""
                )
                .expectBody()
                .jsonPath("$.status").isEqualTo("ABANDONED")
                .jsonPath("$.revision").isEqualTo(4);

        verify(service).abandonDraft(
                PROJECT_ID,
                DRAFT_ID,
                "\"push-profile-draft-3\"",
                "abandon-profile-request-1"
        );
    }

    private ProfileDraft draft(
            long revision,
            ValidationState validationState
    ) {
        Instant now = Instant.parse("2026-08-02T15:00:00Z");
        return new ProfileDraft(
                DRAFT_ID,
                PROJECT_ID,
                FAMILY_ID,
                null,
                DraftStatus.DRAFT,
                revision,
                compiler.preset(PresetCode.RECOMMENDED),
                validationState,
                List.of(),
                null,
                "owner-id",
                now,
                "owner-id",
                now
        );
    }
}
