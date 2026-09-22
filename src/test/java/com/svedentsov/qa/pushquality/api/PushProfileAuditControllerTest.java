package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushProfileAuditService;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushProfileAuditContracts.PushProfileAuditItem;
import com.svedentsov.qa.pushquality.domain.PushProfileAuditContracts.PushProfileAuditPage;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.*;

class PushProfileAuditControllerTest {
    private final UUID project = UUID.randomUUID();
    private final UUID family = UUID.randomUUID();
    private final PushProfileAuditService service = mock(PushProfileAuditService.class);
    private final WebTestClient client = WebTestClient.bindToController(new PushProfileAuditController(service))
        .webFilter(new PushQualityFailureApiMapper()).build();

    private String endpoint() {
        return "/api/v1/projects/" + project + "/push-evaluation-profile-families/" + family + "/audits";
    }

    @Test
    void exposesFilenameAndExactVersionWithDefaultPageAndNoStore() {
        UUID run = UUID.randomUUID();
        UUID profile = UUID.randomUUID();
        var item = new PushProfileAuditItem(run, "synthetic.csv", profile, 8, Instant.parse("2026-09-22T10:00:00Z"));
        when(service.list(project, family, 0, 20)).thenReturn(Mono.just(
            new PushProfileAuditPage(project, family, 0, 20, 1, 1, List.of(item))));
        client.get().uri(endpoint()).exchange().expectStatus().isOk()
            .expectHeader().valueEquals("Cache-Control", "no-store")
            .expectBody().jsonPath("$.projectId").isEqualTo(project.toString())
            .jsonPath("$.profileFamilyId").isEqualTo(family.toString())
            .jsonPath("$.items[0].runId").isEqualTo(run.toString())
            .jsonPath("$.items[0].profileId").isEqualTo(profile.toString())
            .jsonPath("$.items[0].profileVersion").isEqualTo(8)
            .jsonPath("$.items[0].sourceFilename").isEqualTo("synthetic.csv")
            .jsonPath("$.totalItems").isEqualTo(1);
    }

    @Test
    void forwardsPaginationAndPreservesEmptyPageTotals() {
        when(service.list(project, family, 5, 10)).thenReturn(Mono.just(
            new PushProfileAuditPage(project, family, 5, 10, 2, 1, List.of())));
        client.get().uri(endpoint() + "?page=5&size=10").exchange().expectStatus().isOk()
            .expectBody().jsonPath("$.page").isEqualTo(5)
            .jsonPath("$.size").isEqualTo(10).jsonPath("$.totalItems").isEqualTo(2)
            .jsonPath("$.items").isEmpty();
    }

    @Test
    void mapsInvalidWindowsToBadRequest() {
        when(service.list(project, family, -1, 20)).thenReturn(Mono.error(new PushQualityFailure(
            PushQualityFailure.FailureKind.BAD_REQUEST, "PUSH_PROFILE_AUDITS_PAGE_INVALID")));
        client.get().uri(endpoint() + "?page=-1").exchange().expectStatus().isBadRequest();
    }

    @Test
    void rejectsNonNumericPageBeforeCallingService() {
        client.get().uri(endpoint() + "?page=invalid").exchange().expectStatus().isBadRequest();
        verifyNoInteractions(service);
    }
}
