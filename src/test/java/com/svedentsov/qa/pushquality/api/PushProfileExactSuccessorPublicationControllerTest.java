package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application
        .PushProfilePublicationLifecycleService;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts
        .ProfileVersion;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushProfileExactSuccessorPublicationControllerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "71000000-0000-0000-0000-000000000001"
    );
    private static final UUID DRAFT_ID = UUID.fromString(
        "71000000-0000-0000-0000-000000000002"
    );
    private static final UUID SOURCE_PROFILE_ID = UUID.fromString(
        "71000000-0000-0000-0000-000000000003"
    );
    private static final UUID EVALUATOR_VERSION_ID = UUID.fromString(
        "71000000-0000-0000-0000-000000000004"
    );

    @Test
    void forwardsEveryFailClosedExpectationAndDisablesCaching() {
        PushProfilePublicationLifecycleService service = mock(
            PushProfilePublicationLifecycleService.class
        );
        ProfileVersion version = mock(ProfileVersion.class);
        when(service.publishExactSuccessorAndMakeDefault(
            eq(PROJECT_ID),
            eq(DRAFT_ID),
            eq("\"push-profile-draft-v1-7\""),
            eq("exact-successor-key"),
            eq(SOURCE_PROFILE_ID),
            eq(31),
            eq("a".repeat(64)),
            eq(true),
            eq(32),
            eq(1),
            eq("b".repeat(64)),
            anyList()
        )).thenReturn(Mono.just(version));
        WebTestClient client = WebTestClient.bindToController(
            new PushProfileLifecycleController(service)
        ).build();

        client.post()
            .uri("/api/v1/projects/{projectId}"
                    + "/push-evaluation-profile-drafts/{draftId}"
                    + "/publish-exact-successor-and-make-default",
                PROJECT_ID,
                DRAFT_ID)
            .header(
                HttpHeaders.IF_MATCH,
                "\"push-profile-draft-v1-7\""
            )
            .header("Idempotency-Key", "exact-successor-key")
            .bodyValue(Map.of(
                "expectedSourceProfileId", SOURCE_PROFILE_ID,
                "expectedSourceVersion", 31,
                "expectedSourceSnapshotDigest", "a".repeat(64),
                "expectedSourceDefault", true,
                "expectedTargetVersion", 32,
                "expectedActiveEvaluatorCount", 1,
                "expectedActiveEvaluatorCatalogDigest", "b".repeat(64),
                "expectedActiveEvaluatorHeads", List.of(Map.of(
                    "evaluatorCode", "TOV_EXAMPLE",
                    "evaluatorVersionId", EVALUATOR_VERSION_ID,
                    "policyVersion", "stored-evaluator-version-2"
                ))
            ))
            .exchange()
            .expectStatus().isOk()
            .expectHeader().valueEquals(
                HttpHeaders.CACHE_CONTROL,
                "no-store"
            );

        verify(service).publishExactSuccessorAndMakeDefault(
            PROJECT_ID,
            DRAFT_ID,
            "\"push-profile-draft-v1-7\"",
            "exact-successor-key",
            SOURCE_PROFILE_ID,
            31,
            "a".repeat(64),
            true,
            32,
            1,
            "b".repeat(64),
            List.of(new PushProfilePublicationLifecycleService
                .ExpectedEvaluatorHeadInput(
                    "TOV_EXAMPLE",
                    EVALUATOR_VERSION_ID,
                    "stored-evaluator-version-2"
                ))
        );
    }

    @Test
    void rejectsUnknownNestedEvaluatorHeadProperty() {
        PushProfilePublicationLifecycleService service = mock(
            PushProfilePublicationLifecycleService.class
        );
        WebTestClient client = WebTestClient.bindToController(
            new PushProfileLifecycleController(service)
        ).build();

        client.post()
            .uri("/api/v1/projects/{projectId}"
                    + "/push-evaluation-profile-drafts/{draftId}"
                    + "/publish-exact-successor-and-make-default",
                PROJECT_ID,
                DRAFT_ID)
            .header(
                HttpHeaders.IF_MATCH,
                "\"push-profile-draft-v1-7\""
            )
            .header("Idempotency-Key", "exact-successor-key")
            .bodyValue(Map.of(
                "expectedSourceProfileId", SOURCE_PROFILE_ID,
                "expectedSourceVersion", 31,
                "expectedSourceSnapshotDigest", "a".repeat(64),
                "expectedSourceDefault", true,
                "expectedTargetVersion", 32,
                "expectedActiveEvaluatorCount", 1,
                "expectedActiveEvaluatorCatalogDigest", "b".repeat(64),
                "expectedActiveEvaluatorHeads", List.of(Map.of(
                    "evaluatorCode", "TOV_EXAMPLE",
                    "evaluatorVersionId", EVALUATOR_VERSION_ID,
                    "policyVersion", "stored-evaluator-version-2",
                    "unsupportedHeadOverride", true
                ))
            ))
            .exchange()
            .expectStatus().isBadRequest();

        verifyNoInteractions(service);
    }
}
