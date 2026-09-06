package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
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
import static org.mockito.Mockito.*;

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
    private PushProjectScopeAuthorizer authorizer;
    private PushPermissionPort permissions;
    private PushGlobalEvaluatorPort evaluators;

    @BeforeEach
    void setUp() {
        authorizer = mock(
            PushProjectScopeAuthorizer.class
        );
        permissions = mock(
            PushPermissionPort.class
        );
        evaluators = mock(
            PushGlobalEvaluatorPort.class
        );
        when(authorizer.requireProjectAccess(PROJECT_ID))
            .thenReturn(Mono.just(mock(PushActor.class)));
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
        when(version.contentDigest()).thenReturn("b".repeat(64));
        when(version.compiledPrompt()).thenReturn("Saved instruction {{title}}");
        when(version.modelConfiguration()).thenReturn(
            PushEvaluatorPromptContracts.ModelConfiguration.DEFAULT
        );
        when(version.lintIssues()).thenReturn(List.of());
        when(version.createdBy()).thenReturn("author");
        when(version.createdAt()).thenReturn(NOW);
        when(version.current()).thenReturn(true);
        PushEvaluatorPromptContracts.RuntimeConfiguration runtime = mock(
            PushEvaluatorPromptContracts.RuntimeConfiguration.class
        );
        PushEvaluatorPromptContracts.OutputConfiguration output = mock(
            PushEvaluatorPromptContracts.OutputConfiguration.class
        );
        when(version.runtimeConfiguration()).thenReturn(runtime);
        GlobalEvaluatorContent content = mock(GlobalEvaluatorContent.class);
        when(content.objective()).thenReturn("Saved objective");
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

    @Test
    void readerGetsDefinitionLibraryWithoutAdminOrExecutionData() {
        client.get()
            .uri("/api/v1/projects/{projectId}/push-evaluator-definitions", PROJECT_ID)
            .exchange()
            .expectStatus().isOk()
            .expectHeader().valueEquals(HttpHeaders.CACHE_CONTROL, "no-store")
            .expectBody()
            .jsonPath("$.contractVersion").isEqualTo("push-global-evaluator-contract-v1")
            .jsonPath("$.evaluators[0].evaluatorCode").isEqualTo("CUSTOM_CHECK")
            .jsonPath("$.evaluators[0].currentVersionId").isEqualTo(VERSION_ID.toString())
            .jsonPath("$.evaluators[0].compiledPrompt").doesNotExist()
            .jsonPath("$.evaluators[0].traces").doesNotExist()
            .jsonPath("$.evaluators[0].expectedResults").doesNotExist();

        verify(permissions, never()).requireAdminControlPlane(anyString());
        verify(evaluators, never()).findHistory(anyString());
        verify(evaluators, never()).findVersion("CUSTOM_CHECK", VERSION_ID);
    }

    @Test
    void readerGetsDefinitionAndExactSavedPromptWithoutAdminPermission() {
        client.get()
            .uri("/api/v1/projects/{projectId}/push-evaluators/CUSTOM_CHECK/definition", PROJECT_ID)
            .exchange()
            .expectStatus().isOk()
            .expectHeader().valueEquals(HttpHeaders.CACHE_CONTROL, "no-store")
            .expectHeader().valueEquals(HttpHeaders.ETAG, "\"push-global-evaluator-CUSTOM_CHECK-1\"")
            .expectBody()
            .jsonPath("$.definition.evaluatorCode").isEqualTo("CUSTOM_CHECK")
            .jsonPath("$.versions[0].versionId").isEqualTo(VERSION_ID.toString())
            .jsonPath("$.traces").doesNotExist()
            .jsonPath("$.expectedResults").doesNotExist();

        client.get()
            .uri("/api/v1/projects/{projectId}/push-evaluators/CUSTOM_CHECK/definition/versions/{versionId}", PROJECT_ID, VERSION_ID)
            .exchange()
            .expectStatus().isOk()
            .expectHeader().valueEquals(HttpHeaders.CACHE_CONTROL, "no-store")
            .expectHeader().valueEquals(HttpHeaders.ETAG, "\"push-global-evaluator-CUSTOM_CHECK-1\"")
            .expectBody()
            .jsonPath("$.versionId").isEqualTo(VERSION_ID.toString())
            .jsonPath("$.content.objective").isEqualTo("Saved objective")
            .jsonPath("$.compiledPrompt").isEqualTo("Saved instruction {{title}}")
            .jsonPath("$.modelConfiguration").isNotEmpty()
            .jsonPath("$.runtimeConfiguration").isNotEmpty()
            .jsonPath("$.traces").doesNotExist()
            .jsonPath("$.expectedResults").doesNotExist();

        verify(permissions, never()).requireAdminControlPlane(anyString());
    }

    @Test
    void rejectsBothDefinitionRoutesForForeignProjectBeforeStorageAccess() {
        UUID foreignProject = UUID.randomUUID();
        when(authorizer.requireProjectAccess(foreignProject))
            .thenReturn(Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.NOT_FOUND, "PROJECT_NOT_FOUND"
            )));

        client.get()
            .uri("/api/v1/projects/{projectId}/push-evaluators/CUSTOM_CHECK/definition", foreignProject)
            .exchange().expectStatus().isNotFound();
        client.get()
            .uri("/api/v1/projects/{projectId}/push-evaluators/CUSTOM_CHECK/definition/versions/{versionId}", foreignProject, VERSION_ID)
            .exchange().expectStatus().isNotFound();
        client.get()
            .uri("/api/v1/projects/{projectId}/push-evaluator-definitions", foreignProject)
            .exchange().expectStatus().isNotFound();
        verifyNoInteractions(evaluators);
    }

    @Test
    void rejectsBothDefinitionRoutesWithoutProfileRead() {
        when(permissions.require(PUSH_QUALITY_PROFILE_READ))
            .thenReturn(Mono.error(new AccessDeniedException("read denied")));

        client.get()
            .uri("/api/v1/projects/{projectId}/push-evaluators/CUSTOM_CHECK/definition", PROJECT_ID)
            .exchange().expectStatus().isForbidden();
        client.get()
            .uri("/api/v1/projects/{projectId}/push-evaluators/CUSTOM_CHECK/definition/versions/{versionId}", PROJECT_ID, VERSION_ID)
            .exchange().expectStatus().isForbidden();
        client.get()
            .uri("/api/v1/projects/{projectId}/push-evaluator-definitions", PROJECT_ID)
            .exchange().expectStatus().isForbidden();
        verifyNoInteractions(evaluators);
    }

    @Test
    void unknownVersionReturns404WithoutFallingBackToCurrent() {
        UUID unknownVersion = UUID.randomUUID();
        when(evaluators.findVersion("CUSTOM_CHECK", unknownVersion))
            .thenReturn(Mono.empty());

        client.get()
            .uri("/api/v1/projects/{projectId}/push-evaluators/CUSTOM_CHECK/definition/versions/{versionId}", PROJECT_ID, unknownVersion)
            .exchange().expectStatus().isNotFound();
        verify(evaluators, never()).findVersion("CUSTOM_CHECK", VERSION_ID);
    }
}
