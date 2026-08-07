package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionPlan;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfileDefaultPort
        .DefaultEvent;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfileDefaultService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfileDefaultService
        .DefaultSelection;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort
        .StoredPublication;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationService;
import com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .PUBLICATION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .RUNTIME_CONFIGURATION_VERSION;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushEvaluatorProfileV1PublicationControllerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID VERSION_ID = UUID.fromString(
            "30000000-0000-0000-0000-000000000001"
    );
    private static final UUID PUBLICATION_ID = UUID.fromString(
            "40000000-0000-0000-0000-000000000001"
    );
    private static final UUID DEFAULT_EVENT_ID = UUID.fromString(
            "50000000-0000-0000-0000-000000000001"
    );
    private static final String HASH = "a".repeat(64);
    private static final Instant NOW = Instant.parse(
            "2026-08-09T10:00:00Z"
    );

    private PushEvaluatorProfilePublicationService publications;
    private PushEvaluatorProfileDefaultService defaults;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        publications = mock(PushEvaluatorProfilePublicationService.class);
        defaults = mock(PushEvaluatorProfileDefaultService.class);
        client = WebTestClient.bindToController(
                new PushEvaluatorProfileV1PublicationController(
                        publications,
                        defaults
                )
        ).build();
    }

    @Test
    void validatedControllerRemainsProxyableAtApplicationStartup() {
        assertFalse(Modifier.isFinal(
                PushEvaluatorProfileV1PublicationController.class
                        .getModifiers()
        ));
    }

    @Test
    void exposesPublicationAndDefaultRoutesWithExactVersionAndNoStore() {
        StoredPublication stored = storedPublication();
        DefaultSelection selection = defaultSelection(stored);
        when(publications.publishBindings(
                org.mockito.ArgumentMatchers.eq(PROJECT_ID),
                org.mockito.ArgumentMatchers.eq(PROFILE_ID),
                org.mockito.ArgumentMatchers.eq(1L),
                org.mockito.ArgumentMatchers.anyList()
        )).thenReturn(Mono.just(stored));
        when(publications.find(PROJECT_ID, PROFILE_ID, 1L))
                .thenReturn(Mono.just(stored));
        when(defaults.select(PROJECT_ID, PROFILE_ID, 1L))
                .thenReturn(Mono.just(selection));
        when(defaults.current(PROJECT_ID))
                .thenReturn(Mono.just(selection));

        client.post()
                .uri(publicationUri(), PROJECT_ID, PROFILE_ID, 1)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"bindings":[{"evaluatorCode":"TOV_TITLE_LENGTH",
                        "evaluatorVersionId":"%s"}]}
                        """.formatted(VERSION_ID))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )
                .expectBody()
                .jsonPath("$.publication.bindings[0].evaluatorVersionId")
                .isEqualTo(VERSION_ID.toString());

        client.get()
                .uri(publicationUri(), PROJECT_ID, PROFILE_ID, 1)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )
                .expectBody()
                .jsonPath("$.id").isEqualTo(PUBLICATION_ID.toString());

        client.post()
                .uri(defaultUri(), PROJECT_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"profileId":"%s","profileVersion":1}
                        """.formatted(PROFILE_ID))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )
                .expectBody()
                .jsonPath("$.event.id")
                .isEqualTo(DEFAULT_EVENT_ID.toString());

        client.get()
                .uri(defaultUri(), PROJECT_ID)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )
                .expectBody()
                .jsonPath("$.publication.id")
                .isEqualTo(PUBLICATION_ID.toString());

        verify(defaults).select(PROJECT_ID, PROFILE_ID, 1L);
        verify(defaults).current(PROJECT_ID);
    }

    @Test
    void rejectsMissingExactEvaluatorVersionBeforeCallingService() {
        client.post()
                .uri(publicationUri(), PROJECT_ID, PROFILE_ID, 1)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"bindings":[{"evaluatorCode":"TOV_TITLE_LENGTH"}]}
                        """)
                .exchange()
                .expectStatus().isBadRequest();

        verifyNoInteractions(publications, defaults);
    }

    @Test
    void rejectsInvalidDefaultTargetBeforeCallingService() {
        client.post()
                .uri(defaultUri(), PROJECT_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"profileId":null,"profileVersion":0}
                        """)
                .exchange()
                .expectStatus().isBadRequest();

        verifyNoInteractions(publications, defaults);
    }

    private static String publicationUri() {
        return "/api/v1/projects/{projectId}/push-evaluation-profiles/"
                + "{profileId}/versions/{profileVersion}/"
                + "evaluator-publication";
    }

    private static String defaultUri() {
        return "/api/v1/projects/{projectId}/push-evaluation-profiles/"
                + "evaluator-default";
    }

    private static StoredPublication storedPublication() {
        EvaluatorBinding binding = new EvaluatorBinding(
                "TOV_TITLE_LENGTH",
                "TONE",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                VERSION_ID,
                1,
                HASH,
                "evaluator-version:" + VERSION_ID + ":1",
                HASH,
                PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
        );
        List<EvaluatorBinding> bindings = List.of(binding);
        EvaluatorPromptLineage lineage = EvaluatorPromptLineage.materialized(
                bindings,
                HASH
        );
        RuntimeConfiguration runtime = new RuntimeConfiguration(
                RUNTIME_CONFIGURATION_VERSION,
                PROFILE_ID,
                PushEvaluationProfileSchemaCatalog.CURRENT,
                HASH,
                "DECISION",
                null,
                lineage
        );
        Publication publication = new Publication(
                PUBLICATION_VERSION,
                PROJECT_ID,
                PROFILE_ID,
                1,
                bindings,
                PushEvaluatorExecutionPlan.compileBindings(bindings).digest(),
                NOW,
                runtime
        );
        return new StoredPublication(
                PUBLICATION_ID,
                publication,
                "admin",
                NOW
        );
    }

    private static DefaultSelection defaultSelection(
            StoredPublication publication
    ) {
        return new DefaultSelection(
                new DefaultEvent(
                        DEFAULT_EVENT_ID,
                        PROJECT_ID,
                        PUBLICATION_ID,
                        "admin",
                        NOW
                ),
                publication
        );
    }
}
