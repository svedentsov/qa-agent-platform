package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application
        .PushProjectDictionaryService;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ReferenceEditor;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ReferenceType;
import com.svedentsov.qa.pushquality.domain
        .PushProjectDictionaryContracts.DraftStatus;
import com.svedentsov.qa.pushquality.domain
        .PushProjectDictionaryContracts.ProjectDictionaryDraft;
import com.svedentsov.qa.pushquality.domain
        .PushProjectDictionaryContracts
        .PublishedProjectDictionaryVersion;
import com.svedentsov.qa.pushquality.domain
        .PushProjectDictionaryContracts.DictionaryEntry;
import com.svedentsov.qa.pushquality.domain
        .PushProjectDictionaryContracts.DictionaryTypeState;
import com.svedentsov.qa.pushquality.domain
        .PushProjectDictionaryContracts.VersionStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushProjectDictionaryControllerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID DRAFT_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID VERSION_ID = UUID.fromString(
            "30000000-0000-0000-0000-000000000001"
    );
    private static final String ETAG =
            "\"push-project-dictionary-draft-1\"";
    private static final String DISPLAY_NAME = "Замены";
    private static final String DESCRIPTION =
            "Нежелательные варианты и рекомендуемые замены.";

    private PushProjectDictionaryService service;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        service = mock(PushProjectDictionaryService.class);
        client = WebTestClient.bindToController(
                new PushProjectDictionaryController(service)
        ).build();
    }

    @Test
    void createsAndUpdatesTypedDraftWithHttpConcurrencyContract() {
        ProjectDictionaryDraft draft = draft();
        DictionaryEntry entry = draft.entries().getFirst();
        when(service.createDraft(
                PROJECT_ID,
                ReferenceType.WORD_REPLACEMENTS,
                null,
                DISPLAY_NAME,
                DESCRIPTION,
                List.of(entry),
                "reference-create-key"
        )).thenReturn(Mono.just(draft));
        when(service.updateDraft(
                PROJECT_ID,
                DRAFT_ID,
                ETAG,
                DISPLAY_NAME,
                DESCRIPTION,
                List.of(entry)
        )).thenReturn(Mono.just(draft));

        client.post()
                .uri(base() + "/push-project-dictionary-drafts", PROJECT_ID)
                .header("Idempotency-Key", "reference-create-key")
                .bodyValue(new PushProjectDictionaryController
                        .CreateProjectDictionaryDraftRequest(
                                ReferenceType.WORD_REPLACEMENTS,
                                null,
                                DISPLAY_NAME,
                                DESCRIPTION,
                                List.of(entry)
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
                                + "/push-project-dictionary-drafts/"
                                + DRAFT_ID
                )
                .expectBody()
                .jsonPath("$.type")
                .isEqualTo("WORD_REPLACEMENTS")
                .jsonPath("$.entries[0].term").isEqualTo("старое")
                .jsonPath("$.entries[0].value").isEqualTo("новое");

        client.patch()
                .uri(
                        base() + "/push-project-dictionary-drafts/{draftId}",
                        PROJECT_ID,
                        DRAFT_ID
                )
                .header(HttpHeaders.IF_MATCH, ETAG)
                .bodyValue(new PushProjectDictionaryController
                        .UpdateProjectDictionaryDraftRequest(
                                DISPLAY_NAME,
                                DESCRIPTION,
                                List.of(entry)
                        ))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ETAG, ETAG);
    }

    @Test
    void abandonsTheMutableDraftWithHttpConcurrencyContract() {
        when(service.abandonDraft(PROJECT_ID, DRAFT_ID, ETAG))
                .thenReturn(Mono.empty());

        client.delete()
                .uri(
                        base() + "/push-project-dictionary-drafts/{draftId}",
                        PROJECT_ID,
                        DRAFT_ID
                )
                .header(HttpHeaders.IF_MATCH, ETAG)
                .exchange()
                .expectStatus().isNoContent()
                .expectHeader().valueEquals(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )
                .expectBody().isEmpty();

        verify(service).abandonDraft(PROJECT_ID, DRAFT_ID, ETAG);
    }

    @Test
    void exposesStatePublicationAndImmutableVersionReads() {
        ProjectDictionaryDraft draft = draft();
        PublishedProjectDictionaryVersion version = version();
        when(service.listState(PROJECT_ID)).thenReturn(Flux.just(
                new DictionaryTypeState(
                        ReferenceType.WORD_REPLACEMENTS,
                        ReferenceEditor.TWO_COLUMN_TABLE,
                        draft,
                        version
                )
        ));
        when(service.publishDraft(
                PROJECT_ID,
                DRAFT_ID,
                ETAG,
                "reference-publish-key"
        )).thenReturn(Mono.just(version));
        when(service.listPublished(
                PROJECT_ID,
                ReferenceType.WORD_REPLACEMENTS
        )).thenReturn(Flux.just(version));
        when(service.getPublished(
                PROJECT_ID,
                ReferenceType.WORD_REPLACEMENTS,
                VERSION_ID
        )).thenReturn(Mono.just(version));

        client.get().uri(
                        base() + "/push-project-dictionaries",
                        PROJECT_ID
                )
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].editor")
                .isEqualTo("TWO_COLUMN_TABLE")
                .jsonPath("$[0].latestPublished.version").isEqualTo(1);
        client.post().uri(
                        base() + "/push-project-dictionary-drafts/{draftId}"
                                + "/publish",
                        PROJECT_ID,
                        DRAFT_ID
                )
                .header(HttpHeaders.IF_MATCH, ETAG)
                .header("Idempotency-Key", "reference-publish-key")
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.contentDigest").isEqualTo("b".repeat(64));
        client.get().uri(
                        base() + "/push-project-dictionary-versions/{type}",
                        PROJECT_ID,
                        ReferenceType.WORD_REPLACEMENTS
                )
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].id").isEqualTo(VERSION_ID.toString());
        client.get().uri(
                        base() + "/push-project-dictionary-versions/{type}/"
                                + "{versionId}",
                        PROJECT_ID,
                        ReferenceType.WORD_REPLACEMENTS,
                        VERSION_ID
                )
                .exchange()
                .expectStatus().isOk();

        verify(service).publishDraft(
                PROJECT_ID,
                DRAFT_ID,
                ETAG,
                "reference-publish-key"
        );
    }

    private static String base() {
        return "/api/v1/projects/{projectId}";
    }

    private static ProjectDictionaryDraft draft() {
        Instant now = Instant.parse("2026-08-04T12:00:00Z");
        return new ProjectDictionaryDraft(
                DRAFT_ID,
                PROJECT_ID,
                ReferenceType.WORD_REPLACEMENTS,
                DISPLAY_NAME,
                DESCRIPTION,
                null,
                DraftStatus.DRAFT,
                1,
                List.of(new DictionaryEntry(
                        UUID.fromString(
                                "40000000-0000-0000-0000-000000000001"
                        ),
                        "старое",
                        "новое",
                        null
                )),
                "a".repeat(64),
                "user-id",
                now,
                "user-id",
                now
        );
    }

    private static PublishedProjectDictionaryVersion version() {
        Instant now = Instant.parse("2026-08-04T12:01:00Z");
        return new PublishedProjectDictionaryVersion(
                VERSION_ID,
                PROJECT_ID,
                ReferenceType.WORD_REPLACEMENTS,
                DISPLAY_NAME,
                DESCRIPTION,
                1,
                VersionStatus.PUBLISHED,
                draft().entries(),
                "b".repeat(64),
                "user-id",
                now
        );
    }
}
