package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushProfilePublicationLifecycleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushProfileFamilyRemovalControllerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID FAMILY_ID = UUID.fromString(
        "30000000-0000-0000-0000-000000000001"
    );

    private PushProfilePublicationLifecycleService service;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        service = mock(PushProfilePublicationLifecycleService.class);
        client = WebTestClient.bindToController(
            new PushProfileLifecycleController(service)
        ).build();
    }

    @Test
    void removesFamilyWithNoContentAndNoStore() {
        when(service.removeFamily(
            PROJECT_ID,
            FAMILY_ID,
            "remove-family-key"
        )).thenReturn(Mono.empty());

        client.delete()
            .uri(
                "/api/v1/projects/{projectId}"
                    + "/push-evaluation-profile-families/{familyId}",
                PROJECT_ID,
                FAMILY_ID
            )
            .header("Idempotency-Key", "remove-family-key")
            .exchange()
            .expectStatus().isNoContent()
            .expectHeader().valueEquals(
                HttpHeaders.CACHE_CONTROL,
                "no-store"
            );

        verify(service).removeFamily(
            PROJECT_ID,
            FAMILY_ID,
            "remove-family-key"
        );
    }
}
