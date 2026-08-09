package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProfileDraftPort;
import com.svedentsov.qa.pushquality.application.PushProfilePublicationLifecyclePort;
import com.svedentsov.qa.pushquality.application.PushProfilePublicationLifecycleService;
import com.svedentsov.qa.pushquality.application.PushProfilePublicationCompiler;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application
        .PushEvaluatorVersionBindingResolver;
import com.svedentsov.qa.pushquality.application
        .PushEvaluatorProfilePublicationService;
import com.svedentsov.qa.pushquality.application
        .PushEvaluatorProfileDefaultService;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushProfilePublishAuthorizationWebTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID DRAFT_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );

    @Test
    void deniesPublishBeforeReadingOrWritingWithoutPublishPermission() {
        PushProjectScopeAuthorizer projectAuthorizer = mock(
                PushProjectScopeAuthorizer.class
        );
        PermissionDecisionService permissions = mock(
                PermissionDecisionService.class
        );
        PushProfileDraftPort drafts = mock(PushProfileDraftPort.class);
        PushProfilePublicationLifecyclePort lifecycle = mock(
                PushProfilePublicationLifecyclePort.class
        );
        PushProfilePublicationCompiler compiler = mock(
                PushProfilePublicationCompiler.class
        );
        PushEvaluatorVersionBindingResolver evaluatorVersions = mock(
                PushEvaluatorVersionBindingResolver.class
        );
        PushEvaluatorProfilePublicationService evaluatorPublications = mock(
                PushEvaluatorProfilePublicationService.class
        );
        PushEvaluatorProfileDefaultService evaluatorDefaults = mock(
                PushEvaluatorProfileDefaultService.class
        );
        when(projectAuthorizer.requireProjectAccess(PROJECT_ID))
                .thenReturn(Mono.just(identity()));
        when(permissions.require(anyString())).thenAnswer(invocation -> {
            String permission = invocation.getArgument(0);
            return Mono.error(new AccessDeniedException("denied"));
        });

        PushProfilePublicationLifecycleService service =
                new PushProfilePublicationLifecycleService(
                        projectAuthorizer,
                        permissions,
                        drafts,
                        lifecycle,
                        compiler,
                        evaluatorVersions,
                        evaluatorPublications,
                        evaluatorDefaults,
                        Clock.systemUTC()
                );
        WebTestClient client = WebTestClient.bindToController(
                        new PushProfileLifecycleController(service)
                )
                .build();

        client.post()
                .uri("/api/v1/projects/{projectId}"
                                + "/push-evaluation-profile-drafts/{draftId}"
                                + "/publish",
                        PROJECT_ID,
                        DRAFT_ID)
                .header(HttpHeaders.IF_MATCH,
                        "\"push-profile-draft-v1-1\"")
                .header("Idempotency-Key", "publish-test")
                .exchange()
                .expectStatus().isForbidden();

        verifyNoInteractions(
                drafts,
                lifecycle,
                compiler,
                evaluatorVersions,
                evaluatorPublications,
                evaluatorDefaults
        );
    }

    private static RequestIdentity identity() {
        return RequestIdentity.authenticated(
                "publisher@example.test",
                "publisher-id",
                List.of(),
                List.of(),
                List.of(PROJECT_ID.toString()),
                List.of()
        );
    }
}
