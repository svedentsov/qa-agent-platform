package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .ActivateDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .ArchiveDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .CreateDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .StoredEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .StoredEvaluatorPromptDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .StoredEvaluatorPromptVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .OwnershipKind;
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

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_EVALUATOR_ARCHIVE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_EVALUATOR_CREATE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_READ;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluatorDefinitionServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000101"
    );
    private static final Instant NOW = Instant.parse("2026-08-05T12:00:00Z");

    private PushEvaluatorDefinitionPort definitions;
    private PushEvaluatorPromptVersionPort promptVersions;
    private PushEvaluatorDefinitionService service;

    @BeforeEach
    void setUp() {
        PushProjectScopeAuthorizer authorizer = mock(
                PushProjectScopeAuthorizer.class
        );
        PermissionDecisionService permissions = mock(
                PermissionDecisionService.class
        );
        definitions = mock(PushEvaluatorDefinitionPort.class);
        promptVersions = mock(
                PushEvaluatorPromptVersionPort.class
        );
        PushEvaluatorUsagePort usage = mock(PushEvaluatorUsagePort.class);
        when(authorizer.requireProjectAccess(PROJECT_ID))
                .thenReturn(Mono.just(identity()));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(permissions.can(anyString())).thenReturn(Mono.just(true));
        when(definitions.find(any(), anyString())).thenReturn(Mono.empty());
        when(definitions.hasPromptDefinition(any(), anyString()))
                .thenReturn(Mono.just(false));
        when(usage.load(PROJECT_ID)).thenReturn(Flux.empty());
        service = new PushEvaluatorDefinitionService(
                authorizer,
                permissions,
                definitions,
                promptVersions,
                usage,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void createsArbitraryProjectEvaluatorAndFamilyWithoutStaticRegistry() {
        when(definitions.create(any())).thenAnswer(invocation -> Mono.just(
                invocation.<CreateDefinitionCommand>getArgument(0)
                        .definition()
        ));

        var created = service.create(
                PROJECT_ID,
                "CLAIM_POLICY_CHECK",
                "PROJECT_CLAIMS",
                "Проверка утверждений",
                "Проверяет проектные требования к утверждениям.",
                "create-definition-001"
        ).block();

        assertThat(created).isNotNull();
        assertThat(created.evaluatorCode()).isEqualTo("CLAIM_POLICY_CHECK");
        assertThat(created.familyCode()).isEqualTo("PROJECT_CLAIMS");
        assertThat(created.ownership()).isEqualTo(OwnershipKind.PROJECT);
        assertThat(created.lifecycleState()).isEqualTo(LifecycleState.DRAFT);
    }

    @Test
    void rejectsCodeAlreadyPersistedInTheProject() {
        when(definitions.find(PROJECT_ID, "CLAIM_POLICY_CHECK"))
                .thenReturn(Mono.just(stored(
                        "CLAIM_POLICY_CHECK",
                        OwnershipKind.PROJECT,
                        LifecycleState.DRAFT,
                        1
                )));

        assertThatThrownBy(() -> service.create(
                PROJECT_ID,
                "CLAIM_POLICY_CHECK",
                "PROJECT_CLAIMS",
                "Проверка утверждений",
                "Описание",
                "create-definition-002"
        ).block()).isInstanceOf(PushQualityFailure.class)
                .hasMessage("PUSH_EVALUATOR_ALREADY_EXISTS");

        verify(definitions, never()).create(any());
    }

    @Test
    void doesNotInventPackagedDefinitionWhenStorageHasNoRow() {
        assertThatThrownBy(() -> service.get(
                PROJECT_ID,
                "TOV_FRIENDLY_TONE"
        ).block()).isInstanceOf(PushQualityFailure.class)
                .hasMessage("PUSH_EVALUATOR_NOT_FOUND");
    }

    @Test
    void archivesOnlyThePersistedDefinitionWithoutVirtualFallback() {
        StoredEvaluatorDefinition active = stored(
                "PLATFORM_CHECK",
                OwnershipKind.PACKAGED,
                LifecycleState.ACTIVE,
                1
        );
        when(definitions.find(PROJECT_ID, "PLATFORM_CHECK"))
                .thenReturn(Mono.just(active));
        when(definitions.archive(any())).thenAnswer(invocation -> {
            ArchiveDefinitionCommand command = invocation.getArgument(0);
            assertThat(command.virtualPackagedDefinition()).isNull();
            return Mono.just(new StoredEvaluatorDefinition(
                    PROJECT_ID,
                    "PLATFORM_CHECK",
                    "PLATFORM_FAMILY",
                    OwnershipKind.PACKAGED,
                    LifecycleState.ARCHIVED,
                    LifecycleState.ACTIVE,
                    "Проверка",
                    "Описание проверки",
                    2,
                    false,
                    false,
                    "seed",
                    NOW,
                    "user-id",
                    NOW,
                    "user-id",
                    NOW,
                    "Заменена"
            ));
        });

        var archived = service.archive(
                PROJECT_ID,
                "PLATFORM_CHECK",
                "\"push-evaluator-definition-PLATFORM_CHECK-1\"",
                "archive-definition-001",
                "Заменена"
        ).block();

        assertThat(archived).isNotNull();
        assertThat(archived.lifecycleState())
                .isEqualTo(LifecycleState.ARCHIVED);
    }

    @Test
    void activatesExactCustomFamilyOnlyAfterCurrentPromptExists() {
        UUID versionId = UUID.fromString(
                "20000000-0000-0000-0000-000000000101"
        );
        StoredEvaluatorDefinition draft = new StoredEvaluatorDefinition(
                PROJECT_ID,
                "CUSTOM_POLICY_CHECK",
                "CUSTOM_FAMILY",
                OwnershipKind.PROJECT,
                LifecycleState.DRAFT,
                null,
                "Проверка",
                "Описание проверки",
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
        );
        StoredEvaluatorPromptDefinition promptDefinition = mock(
                StoredEvaluatorPromptDefinition.class
        );
        StoredEvaluatorPromptVersion current = mock(
                StoredEvaluatorPromptVersion.class
        );
        when(definitions.find(PROJECT_ID, "CUSTOM_POLICY_CHECK"))
                .thenReturn(Mono.just(draft));
        when(promptVersions.findDefinition(
                PROJECT_ID,
                "CUSTOM_POLICY_CHECK"
        )).thenReturn(Mono.just(promptDefinition));
        when(promptVersions.findCurrent(
                PROJECT_ID,
                "CUSTOM_POLICY_CHECK"
        )).thenReturn(Mono.just(current));
        when(promptDefinition.familyCode()).thenReturn("CUSTOM_FAMILY");
        when(promptDefinition.taskType())
                .thenReturn(CONFIGURABLE_EVALUATOR_EXECUTE);
        when(promptDefinition.currentVersionId()).thenReturn(versionId);
        when(promptDefinition.productionVersionId()).thenReturn(versionId);
        when(current.evaluatorVersionId()).thenReturn(versionId);
        when(current.current()).thenReturn(true);
        when(current.production()).thenReturn(true);
        when(current.runtimeConfiguration())
                .thenReturn(RuntimeConfiguration.DEFAULT_LLM);
        when(definitions.activate(any())).thenAnswer(invocation -> {
            ActivateDefinitionCommand command = invocation.getArgument(0);
            assertThat(command.evaluatorVersionId()).isEqualTo(versionId);
            return Mono.just(new StoredEvaluatorDefinition(
                    PROJECT_ID,
                    "CUSTOM_POLICY_CHECK",
                    "CUSTOM_FAMILY",
                    OwnershipKind.PROJECT,
                    LifecycleState.ACTIVE,
                    null,
                    "Проверка",
                    "Описание проверки",
                    2,
                    false,
                    false,
                    "seed",
                    NOW,
                    "user-id",
                    NOW,
                    null,
                    null,
                    null
            ));
        });

        var activated = service.activate(
                PROJECT_ID,
                "CUSTOM_POLICY_CHECK",
                "\"push-evaluator-definition-CUSTOM_POLICY_CHECK-1\"",
                "activate-definition-001"
        ).block();

        assertThat(activated).isNotNull();
        assertThat(activated.lifecycleState())
                .isEqualTo(LifecycleState.ACTIVE);
        assertThat(activated.familyCode()).isEqualTo("CUSTOM_FAMILY");
    }

    @Test
    void refusesActivationWhenCurrentVersionIsNotProduction() {
        UUID versionId = UUID.fromString(
                "20000000-0000-0000-0000-000000000102"
        );
        StoredEvaluatorDefinition draft = new StoredEvaluatorDefinition(
                PROJECT_ID,
                "CUSTOM_POLICY_CHECK",
                "CUSTOM_FAMILY",
                OwnershipKind.PROJECT,
                LifecycleState.DRAFT,
                null,
                "Проверка",
                "Описание проверки",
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
        );
        StoredEvaluatorPromptDefinition promptDefinition = mock(
                StoredEvaluatorPromptDefinition.class
        );
        StoredEvaluatorPromptVersion current = mock(
                StoredEvaluatorPromptVersion.class
        );
        when(definitions.find(PROJECT_ID, "CUSTOM_POLICY_CHECK"))
                .thenReturn(Mono.just(draft));
        when(promptVersions.findDefinition(
                PROJECT_ID,
                "CUSTOM_POLICY_CHECK"
        )).thenReturn(Mono.just(promptDefinition));
        when(promptVersions.findCurrent(
                PROJECT_ID,
                "CUSTOM_POLICY_CHECK"
        )).thenReturn(Mono.just(current));
        when(promptDefinition.familyCode()).thenReturn("CUSTOM_FAMILY");
        when(promptDefinition.taskType())
                .thenReturn(CONFIGURABLE_EVALUATOR_EXECUTE);
        when(promptDefinition.currentVersionId()).thenReturn(versionId);
        when(promptDefinition.productionVersionId()).thenReturn(null);
        when(current.evaluatorVersionId()).thenReturn(versionId);
        when(current.current()).thenReturn(true);
        when(current.production()).thenReturn(false);
        when(current.runtimeConfiguration())
                .thenReturn(RuntimeConfiguration.DEFAULT_LLM);

        assertThatThrownBy(() -> service.activate(
                PROJECT_ID,
                "CUSTOM_POLICY_CHECK",
                "\"push-evaluator-definition-CUSTOM_POLICY_CHECK-1\"",
                "activate-definition-002"
        ).block()).isInstanceOf(PushQualityFailure.class)
                .hasMessage("PUSH_EVALUATOR_ACTIVATION_NOT_READY");

        verify(definitions, never()).activate(any());
    }

    private static StoredEvaluatorDefinition stored(
            String code,
            OwnershipKind ownership,
            LifecycleState state,
            long revision
    ) {
        return new StoredEvaluatorDefinition(
                PROJECT_ID,
                code,
                "PLATFORM_FAMILY",
                ownership,
                state,
                null,
                "Проверка",
                "Описание проверки",
                revision,
                false,
                false,
                "seed",
                NOW,
                "seed",
                NOW,
                null,
                null,
                null
        );
    }

    private static RequestIdentity identity() {
        return RequestIdentity.authenticated(
                "user@example.test",
                "user-id",
                List.of(),
                List.of(
                        PUSH_QUALITY_PROFILE_READ,
                        PUSH_QUALITY_EVALUATOR_CREATE,
                        PUSH_QUALITY_EVALUATOR_ARCHIVE
                ),
                List.of(PROJECT_ID.toString()),
                List.of()
        );
    }
}
