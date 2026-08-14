package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorCatalogService;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.application.PushEvaluatorUsagePort;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_READ;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushEvaluatorCatalogControllerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID VERSION_ID = UUID.fromString(
        "20000000-0000-0000-0000-000000000001"
    );
    private static final Instant NOW = Instant.parse(
        "2026-08-05T08:00:00Z"
    );
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        PushProjectScopeAuthorizer authorizer = mock(
            PushProjectScopeAuthorizer.class
        );
        PermissionDecisionService permissions = mock(
            PermissionDecisionService.class
        );
        PushGlobalEvaluatorPort evaluators = mock(
            PushGlobalEvaluatorPort.class
        );
        when(authorizer.requireProjectAccess(PROJECT_ID))
            .thenReturn(Mono.just(mock(RequestIdentity.class)));
        when(permissions.require(PUSH_QUALITY_PROFILE_READ))
            .thenReturn(Mono.empty());
        when(permissions.can(anyString())).thenReturn(Mono.just(true));

        StoredGlobalEvaluatorDefinition definition = new StoredGlobalEvaluatorDefinition(
            "CUSTOM_CHECK",
            "CUSTOM_FAMILY",
            "Project quality",
            "Checks one global criterion.",
            LifecycleState.ACTIVE,
            1,
            VERSION_ID,
            VERSION_ID,
            "admin",
            NOW,
            "admin",
            NOW
        );
        StoredGlobalEvaluatorVersion version = mock(StoredGlobalEvaluatorVersion.class);
        when(version.definition()).thenReturn(definition);
        when(version.versionId()).thenReturn(VERSION_ID);
        when(version.version()).thenReturn(1);
        when(version.promptDigest()).thenReturn("a".repeat(64));
        when(version.current()).thenReturn(true);
        PushEvaluatorPromptContracts.RuntimeConfiguration runtime = mock(
            PushEvaluatorPromptContracts.RuntimeConfiguration.class
        );
        PushEvaluatorPromptContracts.OutputConfiguration output = mock(
            PushEvaluatorPromptContracts.OutputConfiguration.class
        );
        when(version.runtimeConfiguration()).thenReturn(runtime);
        GlobalEvaluatorContent content = mock(GlobalEvaluatorContent.class);
        when(content.requiredReferenceTypes()).thenReturn(java.util.Set.of());
        when(version.content()).thenReturn(content);
        when(runtime.output()).thenReturn(output);
        when(output.numeric()).thenReturn(true);
        when(output.scoreScale()).thenReturn(new
            PushEvaluatorPromptContracts.ScoreScale(
                PushEvaluatorPromptContracts.ScoreScale.CURRENT_VERSION,
                PushEvaluatorPromptContracts.ScoreDirection.HIGHER_IS_BETTER,
                PushEvaluatorPromptContracts.ScoreScaleMode.BINARY,
                List.of(BigDecimal.ZERO, BigDecimal.ONE),
                List.of(
                    new PushEvaluatorPromptContracts.ScoreAnchor(
                        BigDecimal.ZERO, "Low", "Criterion is not met."
                    ),
                    new PushEvaluatorPromptContracts.ScoreAnchor(
                        BigDecimal.ONE, "High", "Criterion is met."
                    )
                )
            ));
        when(evaluators.listDefinitions()).thenReturn(Flux.just(definition));
        when(evaluators.findVersion("CUSTOM_CHECK", VERSION_ID))
            .thenReturn(Mono.just(version));
        when(evaluators.findDefinition("CUSTOM_CHECK"))
            .thenReturn(Mono.just(definition));
        when(evaluators.findHistory("CUSTOM_CHECK"))
            .thenReturn(Flux.just(version));

        PushEvaluatorUsagePort usage = projectId -> Flux.error(
            new IllegalStateException("usage unavailable")
        );
        PushEvaluatorCatalogService service = new PushEvaluatorCatalogService(
            authorizer,
            permissions,
            usage,
            evaluators
        );
        client = WebTestClient.bindToController(
                new PushEvaluatorCatalogController(
                    service,
                    new PushEvaluatorCatalogFilterParser()
                )
            )
            .webFilter(new PushQualityFailureApiMapper())
            .build();
    }

    @Test
    void servesGlobalEvaluatorCatalogWithoutProjectCopies() {
        client.get()
            .uri(builder -> builder
                .path("/api/v1/projects/{projectId}/push-evaluators")
                .queryParam("q", "Project")
                .queryParam("familyCode", "CUSTOM_FAMILY")
                .queryParam("mechanism", "SEMANTIC")
                .build(PROJECT_ID))
            .exchange()
            .expectStatus().isOk()
            .expectHeader().valueEquals(HttpHeaders.CACHE_CONTROL, "no-store")
            .expectBody()
            .jsonPath("$.total").isEqualTo(1)
            .jsonPath("$.items[0].evaluatorCode")
            .isEqualTo("CUSTOM_CHECK")
            .jsonPath("$.items[0].versionRef.evaluatorVersionId")
            .isEqualTo(VERSION_ID.toString());
    }
}
