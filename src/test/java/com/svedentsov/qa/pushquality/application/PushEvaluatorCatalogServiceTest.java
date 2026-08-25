package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.OutcomeMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.RuleMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts.ResultValueKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluatorCatalogServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID VERSION_ID = UUID.fromString(
        "20000000-0000-0000-0000-000000000001"
    );
    private static final Instant NOW = Instant.parse(
        "2026-08-05T08:00:00Z"
    );

    private PushProjectScopeAuthorizer projectAuthorizer;
    private PermissionDecisionService permissions;
    private PushGlobalEvaluatorPort evaluators;
    private PushEvaluatorCatalogService service;

    @BeforeEach
    void setUp() {
        projectAuthorizer = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        evaluators = mock(PushGlobalEvaluatorPort.class);
        when(projectAuthorizer.requireProjectAccess(PROJECT_ID))
            .thenReturn(Mono.just(identity()));
        when(permissions.require(PUSH_QUALITY_PROFILE_READ))
            .thenReturn(Mono.empty());
        when(permissions.can(anyString())).thenReturn(Mono.just(true));

        StoredGlobalEvaluatorDefinition active = definition(
            "GLOBAL_SENTIMENT_CHECK",
            LifecycleState.ACTIVE,
            VERSION_ID
        );
        StoredGlobalEvaluatorDefinition draft = definition(
            "GLOBAL_DRAFT_CHECK",
            LifecycleState.DRAFT,
            null
        );
        StoredGlobalEvaluatorVersion version = version(active);
        when(evaluators.listDefinitions()).thenReturn(Flux.just(active, draft));
        when(evaluators.findDefinition("GLOBAL_SENTIMENT_CHECK"))
            .thenReturn(Mono.just(active));
        when(evaluators.findVersion("GLOBAL_SENTIMENT_CHECK", VERSION_ID))
            .thenReturn(Mono.just(version));
        when(evaluators.findHistory("GLOBAL_SENTIMENT_CHECK"))
            .thenReturn(Flux.just(version));
        service = new PushEvaluatorCatalogService(
            projectAuthorizer,
            permissions,
            projectId -> Flux.error(new IllegalStateException("unavailable")),
            evaluators,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void listsGlobalCatalogWithoutProjectProvisioning() {
        var catalog = service.list(
            PROJECT_ID,
            PushEvaluatorCatalogQuery.defaults()
        ).block();

        assertThat(catalog).isNotNull();
        assertThat(catalog.generatedAt()).isEqualTo(NOW);
        assertThat(catalog.items())
            .extracting(item -> item.evaluatorCode())
            .containsExactly("GLOBAL_SENTIMENT_CHECK", "GLOBAL_DRAFT_CHECK");
        assertThat(catalog.items().getFirst().mechanisms())
            .containsExactly(RuleMechanism.SEMANTIC);
        assertThat(catalog.items().getFirst().versionRef()
            .evaluatorVersionId()).isEqualTo(VERSION_ID);
        assertThat(catalog.items().getFirst().resultContract().valueKind())
            .isEqualTo(ResultValueKind.NUMERIC);
        assertThat(catalog.items().getFirst().resultContract()
            .outcomeMapping()).isEqualTo(OutcomeMapping.NUMERIC_LLM_SCORE);
        verify(evaluators).listDefinitions();
        verify(projectAuthorizer).requireProjectAccess(PROJECT_ID);
    }

    @Test
    void filtersArchivedDefinitionsBeforeLoadingTheirVersions() {
        UUID archivedVersionId = UUID.fromString(
            "20000000-0000-0000-0000-000000000099"
        );
        StoredGlobalEvaluatorDefinition active = definition(
            "GLOBAL_SENTIMENT_CHECK",
            LifecycleState.ACTIVE,
            VERSION_ID
        );
        StoredGlobalEvaluatorDefinition archived = definition(
            "ARCHIVED_LEGACY_CHECK",
            LifecycleState.ARCHIVED,
            archivedVersionId
        );
        when(evaluators.listDefinitions()).thenReturn(Flux.just(
            active,
            archived
        ));

        PushEvaluatorCatalogQuery activeOnly = new PushEvaluatorCatalogQuery(
            null,
            null,
            null,
            null,
            null,
            null,
            PushEvaluatorCatalogQuery.LifecycleScope.ACTIVE,
            PushEvaluatorCatalogQuery.Sort.POLICY_ORDER,
            PushEvaluatorCatalogQuery.DEFAULT_LIMIT,
            0
        );

        var catalog = service.list(PROJECT_ID, activeOnly).block();

        assertThat(catalog).isNotNull();
        assertThat(catalog.items())
            .extracting(item -> item.evaluatorCode())
            .containsExactly("GLOBAL_SENTIMENT_CHECK");
        verify(evaluators, never()).findVersion(
            "ARCHIVED_LEGACY_CHECK",
            archivedVersionId
        );
    }

    @Test
    void detailAndHistoryExposeExactGlobalVersion() {
        var detail = service.detail(
            PROJECT_ID,
            "GLOBAL_SENTIMENT_CHECK"
        ).block();

        assertThat(detail).isNotNull();
        assertThat(detail.summary().versionRef().evaluatorVersionId())
            .isEqualTo(VERSION_ID);
        assertThat(detail.versionHistory())
            .extracting(value -> value.evaluatorVersionId())
            .containsExactly(VERSION_ID);
        assertThat(service.historicalDetail(
            PROJECT_ID,
            "GLOBAL_SENTIMENT_CHECK",
            VERSION_ID.toString()
        ).block()).isNotNull();
    }

    @Test
    void rejectsUnknownGlobalVersionWithoutFallback() {
        assertThatThrownBy(() -> service.historicalDetail(
            PROJECT_ID,
            "GLOBAL_SENTIMENT_CHECK",
            UUID.randomUUID().toString()
        ).block())
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_EVALUATOR_VERSION_NOT_FOUND");
    }

    private static StoredGlobalEvaluatorDefinition definition(
        String code,
        LifecycleState state,
        UUID currentVersionId
    ) {
        return new StoredGlobalEvaluatorDefinition(
            code,
            "CONTENT_QUALITY",
            code,
            "Global evaluator",
            state,
            7,
            currentVersionId,
            currentVersionId,
            "admin",
            NOW,
            "admin",
            NOW
        );
    }

    private static StoredGlobalEvaluatorVersion version(
        StoredGlobalEvaluatorDefinition definition
    ) {
        StoredGlobalEvaluatorVersion version = mock(StoredGlobalEvaluatorVersion.class);
        when(version.definition()).thenReturn(definition);
        when(version.versionId()).thenReturn(VERSION_ID);
        when(version.version()).thenReturn(22);
        when(version.promptDigest()).thenReturn("a".repeat(64));
        when(version.runtimeConfiguration()).thenReturn(
            PushEvaluatorProfileBindingResolverTest.numericRuntime()
        );
        GlobalEvaluatorContent content = mock(GlobalEvaluatorContent.class);
        when(content.requiredReferenceTypes()).thenReturn(java.util.Set.of());
        when(version.content()).thenReturn(content);
        when(version.current()).thenReturn(true);
        when(version.production()).thenReturn(true);
        return version;
    }

    private static RequestIdentity identity() {
        return mock(RequestIdentity.class);
    }
}
