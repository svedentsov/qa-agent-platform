package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushProfileCatalogService;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushProfileCatalogControllerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );

    private PushProfileCatalogService service;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        service = mock(PushProfileCatalogService.class);
        client = WebTestClient.bindToController(
                new PushProfileCatalogController(service)
        ).build();
    }

    @Test
    void servesTypedRussianCatalogFromTheV1Path() {
        when(service.catalog(PROJECT_ID)).thenReturn(Mono.just(
                PushProfileCatalogContracts.catalog()
        ));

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
                .jsonPath("$.profileSchemaVersion")
                .isEqualTo("push-evaluation-profile-v1")
                .jsonPath("$.readOnly").isEqualTo(true)
                .jsonPath("$.arbitraryJsonAccepted").isEqualTo(false)
                .jsonPath("$.locale").isEqualTo("ru-RU")
                .jsonPath("$.evaluations").doesNotExist()
                .jsonPath("$.toneOfVoice").doesNotExist()
                .jsonPath("$.references").doesNotExist()
                .jsonPath("$.rawPrompt").doesNotExist();

        verify(service).catalog(PROJECT_ID);
    }

    @Test
    void servesSeparateProfileEditingAndPublicationCapabilities() {
        when(service.capabilities(PROJECT_ID)).thenReturn(Mono.just(
                PushProfileCatalogContracts.capabilities(
                        PROJECT_ID,
                        true,
                        false,
                        true
                )
        ));

        client.get()
                .uri("/api/v1/projects/{projectId}"
                                + "/push-evaluation-profile-capabilities",
                        PROJECT_ID)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )
                .expectBody()
                .jsonPath("$.projectId").isEqualTo(PROJECT_ID.toString())
                .jsonPath("$.readOnly").isEqualTo(false)
                .jsonPath("$.operations.length()").isEqualTo(4)
                .jsonPath("$.operations[0].code")
                .isEqualTo("READ_CATALOG")
                .jsonPath("$.operations[0].allowed").isEqualTo(true)
                .jsonPath("$.operations[1].code")
                .isEqualTo("EDIT_PROFILE")
                .jsonPath("$.operations[1].authorized").isEqualTo(true)
                .jsonPath("$.operations[1].allowed").isEqualTo(true)
                .jsonPath("$.operations[2].code")
                .isEqualTo("PUBLISH_PROFILE")
                .jsonPath("$.operations[2].authorized").isEqualTo(false)
                .jsonPath("$.operations[2].allowed").isEqualTo(false)
                .jsonPath("$.operations[2].requiredPermission")
                .isEqualTo("PUSH_QUALITY_PROFILE_PUBLISH");

        verify(service).capabilities(PROJECT_ID);
    }
}
