package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorCatalogService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionCatalogPort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .StoredEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .StoredEvaluatorPromptDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .StoredEvaluatorPromptVersion;
import com.svedentsov.qa.pushquality.application.PushEvaluatorUsagePort;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .OwnershipKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_READ;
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
        PushEvaluatorPromptVersionPort versions = mock(
                PushEvaluatorPromptVersionPort.class
        );
        StoredEvaluatorPromptVersion version = mock(
                StoredEvaluatorPromptVersion.class
        );
        when(authorizer.requireProjectAccess(PROJECT_ID))
                .thenReturn(Mono.just(identity()));
        when(permissions.require(PUSH_QUALITY_PROFILE_READ))
                .thenReturn(Mono.empty());
        when(permissions.can(anyString())).thenReturn(Mono.just(true));
        when(version.evaluatorVersionId()).thenReturn(VERSION_ID);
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
                                BigDecimal.ZERO,
                                "Не соответствует",
                                "Критерий явно не выполнен."
                        ),
                        new PushEvaluatorPromptContracts.ScoreAnchor(
                                BigDecimal.ONE,
                                "Соответствует",
                                "Критерий полностью выполнен."
                        )
                )
        ));
        when(versions.findCurrent(PROJECT_ID, "CUSTOM_CHECK"))
                .thenReturn(Mono.just(version));
        when(versions.findHistory(PROJECT_ID, "CUSTOM_CHECK"))
                .thenReturn(Flux.just(version));
        when(versions.findDefinition(PROJECT_ID, "CUSTOM_CHECK"))
                .thenReturn(Mono.just(new StoredEvaluatorPromptDefinition(
                        PROJECT_ID,
                        "CUSTOM_CHECK",
                        "CUSTOM_FAMILY",
                        SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                        1,
                        VERSION_ID,
                        VERSION_ID,
                        "user-id",
                        NOW,
                        "user-id",
                        NOW
                )));
        PushEvaluatorDefinitionCatalogPort definitions = projectId ->
                Flux.just(new StoredEvaluatorDefinition(
                        PROJECT_ID,
                        "CUSTOM_CHECK",
                        "CUSTOM_FAMILY",
                        OwnershipKind.PROJECT,
                        LifecycleState.ACTIVE,
                        null,
                        "Проектная проверка",
                        "Проверяет проектное правило.",
                        1,
                        false,
                        false,
                        "user-id",
                        NOW,
                        "user-id",
                        NOW,
                        null,
                        null,
                        null
                ));
        PushEvaluatorUsagePort usage = projectId -> Flux.error(
                new IllegalStateException("usage unavailable")
        );
        PushEvaluatorCatalogService service = new PushEvaluatorCatalogService(
                authorizer,
                permissions,
                usage,
                definitions,
                versions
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
    void servesStoredEvaluatorCatalog() {
        client.get()
                .uri(builder -> builder
                        .path("/api/v1/projects/{projectId}/push-evaluators")
                        .queryParam("q", "Проектная")
                        .queryParam("familyCode", "CUSTOM_FAMILY")
                        .queryParam("mechanism", "SEMANTIC")
                        .build(PROJECT_ID))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )
                .expectBody()
                .jsonPath("$.total").isEqualTo(1)
                .jsonPath("$.items[0].evaluatorCode")
                .isEqualTo("CUSTOM_CHECK")
                .jsonPath("$.items[0].familyCode")
                .isEqualTo("CUSTOM_FAMILY")
                .jsonPath("$.facets.families[0].value")
                .isEqualTo("CUSTOM_FAMILY")
                .jsonPath("$.items[0].policyGroup").doesNotExist()
                .jsonPath("$.items[0].profileGroup").doesNotExist()
                .jsonPath("$.items[0].versionRef.evaluatorVersionId")
                .isEqualTo(VERSION_ID.toString())
                .jsonPath("$.items[0].resultContract.scoreScale.mode")
                .isEqualTo("BINARY");
    }

    @Test
    void servesExactStoredVersionAndRejectsUnknownVersion() {
        client.get()
                .uri("/api/v1/projects/{projectId}/push-evaluators/{code}"
                                + "/versions/{version}",
                        PROJECT_ID,
                        "CUSTOM_CHECK",
                        "stored-evaluator-version-1")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.summary.versionRef.evaluatorVersionId")
                .isEqualTo(VERSION_ID.toString())
                .jsonPath("$.securityDisclosure.rawPromptIncluded")
                .isEqualTo(false);

        client.get()
                .uri("/api/v1/projects/{projectId}/push-evaluators/{code}"
                                + "/versions/{version}",
                        PROJECT_ID,
                        "CUSTOM_CHECK",
                        "missing")
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void rejectsUnknownFilter() {
        client.get()
                .uri("/api/v1/projects/{projectId}/push-evaluators?role=admin",
                        PROJECT_ID)
                .exchange()
                .expectStatus().isBadRequest();
    }

    private static RequestIdentity identity() {
        return RequestIdentity.authenticated(
                "user@example.test",
                "user-id",
                List.of(),
                List.of(PUSH_QUALITY_PROFILE_READ),
                List.of(PROJECT_ID.toString()),
                List.of()
        );
    }
}
