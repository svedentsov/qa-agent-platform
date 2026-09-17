package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushProfileDraftService;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ConfigurablePresetCode;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .DraftStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .ValidationState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushProfileDraftControllerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID DRAFT_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID FAMILY_ID = UUID.fromString(
            "30000000-0000-0000-0000-000000000001"
    );
    private static final String ETAG =
            "\"push-profile-draft-v1-1\"";

    private PushProfileDraftService service;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        service = mock(PushProfileDraftService.class);
        client = WebTestClient.bindToController(
                new PushProfileDraftController(service)
        ).build();
    }

    @Test
    void createsRecommendedDraftWithLocationEtagAndNoStore() {
        ProfileDraft draft = draft(DraftStatus.DRAFT);
        when(service.createRecommendedDraft(
                PROJECT_ID,
                ConfigurablePresetCode.RECOMMENDED,
                "create-key"
        )).thenReturn(Mono.just(draft));

        client.post()
                .uri("/api/v1/projects/{projectId}"
                                + "/push-evaluation-profile-drafts",
                        PROJECT_ID)
                .header("Idempotency-Key", "create-key")
                .bodyValue(new PushProfileDraftController
                        .CreateRecommendedDraftRequest(
                                ConfigurablePresetCode.RECOMMENDED
                        ))
                .exchange()
                .expectStatus().isCreated()
                .expectHeader().valueEquals(HttpHeaders.ETAG, ETAG)
                .expectHeader().valueEquals(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )
                .expectHeader().valueEquals(
                        HttpHeaders.LOCATION,
                        "/api/v1/projects/" + PROJECT_ID
                                + "/push-evaluation-profile-drafts/"
                                + DRAFT_ID
                )
                .expectBody()
                .jsonPath("$.projectId").isEqualTo(PROJECT_ID.toString())
                .jsonPath("$.form.schemaVersion")
                .isEqualTo("push-evaluation-profile-v2")
                .jsonPath("$.form.evaluations").doesNotExist()
                .jsonPath("$.form.evaluatorBindings.length()")
                .isEqualTo(0)
                .jsonPath("$.form.toneOfVoice").doesNotExist();

        verify(service).createRecommendedDraft(
                PROJECT_ID,
                ConfigurablePresetCode.RECOMMENDED,
                "create-key"
        );
    }

    @Test
    void exposesGetPatchValidateAndAbandonRoutes() {
        ProfileDraft draft = draft(DraftStatus.DRAFT);
        when(service.getDraft(PROJECT_ID, DRAFT_ID))
                .thenReturn(Mono.just(draft));
        when(service.updateDraft(
                PROJECT_ID,
                DRAFT_ID,
                ETAG,
                draft.form()
        )).thenReturn(Mono.just(draft));
        when(service.validateDraft(
                PROJECT_ID,
                DRAFT_ID,
                ETAG,
                "validate-key"
        )).thenReturn(Mono.just(draft));
        when(service.abandonDraft(
                PROJECT_ID,
                DRAFT_ID,
                ETAG,
                "abandon-key"
        )).thenReturn(Mono.just(draft(DraftStatus.ABANDONED)));

        client.get()
                .uri(draftUri(), PROJECT_ID, DRAFT_ID)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ETAG, ETAG);
        client.patch()
                .uri(draftUri(), PROJECT_ID, DRAFT_ID)
                .header(HttpHeaders.IF_MATCH, ETAG)
                .bodyValue(new PushProfileDraftController
                        .UpdateDraftRequest(draft.form()))
                .exchange()
                .expectStatus().isOk();
        client.post()
                .uri(draftUri() + "/validate", PROJECT_ID, DRAFT_ID)
                .header(HttpHeaders.IF_MATCH, ETAG)
                .header("Idempotency-Key", "validate-key")
                .exchange()
                .expectStatus().isOk();
        client.post()
                .uri(draftUri() + "/abandon", PROJECT_ID, DRAFT_ID)
                .header(HttpHeaders.IF_MATCH, ETAG)
                .header("Idempotency-Key", "abandon-key")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("ABANDONED");
    }

    @Test
    void createsTheNextVersionDraftWithLocationEtagAndNoStore() {
        ProfileDraft draft = draft(DraftStatus.DRAFT);
        when(service.createDraftFromVersion(
                PROJECT_ID,
                FAMILY_ID,
                2,
                "next-version-key"
        )).thenReturn(Mono.just(draft));

        client.post()
                .uri("/api/v1/projects/{projectId}"
                                + "/push-evaluation-profile-families/"
                                + "{familyId}/versions/{version}/drafts",
                        PROJECT_ID,
                        FAMILY_ID,
                        2)
                .header("Idempotency-Key", "next-version-key")
                .exchange()
                .expectStatus().isCreated()
                .expectHeader().valueEquals(HttpHeaders.ETAG, ETAG)
                .expectHeader().valueEquals(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )
                .expectHeader().valueEquals(
                        HttpHeaders.LOCATION,
                        "/api/v1/projects/" + PROJECT_ID
                                + "/push-evaluation-profile-drafts/"
                                + DRAFT_ID
                );

        verify(service).createDraftFromVersion(
                PROJECT_ID,
                FAMILY_ID,
                2,
                "next-version-key"
        );
    }

    @Test
    void reopensAbandonedDraftWithLocationEtagAndNoStore() {
        ProfileDraft draft = draft(DraftStatus.DRAFT);
        when(service.reopenAbandonedDraft(
                PROJECT_ID,
                FAMILY_ID,
                "reopen-key"
        )).thenReturn(Mono.just(draft));

        client.post()
                .uri("/api/v1/projects/{projectId}"
                                + "/push-evaluation-profile-families/"
                                + "{familyId}/drafts",
                        PROJECT_ID,
                        FAMILY_ID)
                .header("Idempotency-Key", "reopen-key")
                .exchange()
                .expectStatus().isCreated()
                .expectHeader().valueEquals(HttpHeaders.ETAG, ETAG)
                .expectHeader().valueEquals(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )
                .expectHeader().valueEquals(
                        HttpHeaders.LOCATION,
                        "/api/v1/projects/" + PROJECT_ID
                                + "/push-evaluation-profile-drafts/"
                                + DRAFT_ID
                )
                .expectBody()
                .jsonPath("$.status").isEqualTo("DRAFT")
                .jsonPath("$.profileFamilyId")
                .isEqualTo(FAMILY_ID.toString());

        verify(service).reopenAbandonedDraft(
                PROJECT_ID,
                FAMILY_ID,
                "reopen-key"
        );
    }

    private static String draftUri() {
        return "/api/v1/projects/{projectId}"
                + "/push-evaluation-profile-drafts/{draftId}";
    }

    private static ProfileDraft draft(DraftStatus status) {
        Instant now = Instant.parse("2026-08-04T12:00:00Z");
        return new ProfileDraft(
                DRAFT_ID,
                PROJECT_ID,
                FAMILY_ID,
                null,
                null,
                status,
                1,
                PushProfileCatalogContracts.recommendedPreset(),
                ValidationState.DIRTY,
                List.of(),
                null,
                "user-id",
                now,
                "user-id",
                now
        );
    }
}
