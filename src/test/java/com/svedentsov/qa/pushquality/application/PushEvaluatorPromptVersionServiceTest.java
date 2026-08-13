package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .StoredEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptArtifactPort
        .StoredEvaluatorPromptArtifact;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .EvaluatorPromptArtifactReservation;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .PublishEvaluatorPromptVersionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .StoredEvaluatorPromptDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .StoredEvaluatorPromptVersion;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort
        .StoredTemplateDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort
        .StoredTemplateVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts
        .TemplateContent;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .OwnershipKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelBindingMode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .PromptVersionLabel;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROMPT_EDIT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluatorPromptVersionServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID VERSION_1 = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID ARTIFACT_1 = UUID.fromString(
            "30000000-0000-0000-0000-000000000001"
    );
    private static final String EVALUATOR_CODE = "TOV_FRIENDLY_TONE";
    private static final Instant NOW =
            Instant.parse("2026-08-05T12:00:00Z");

    private PushEvaluatorPromptVersionPort versions;
    private PushEvaluatorPromptArtifactPort artifacts;
    private PushEvaluatorTemplatePort templates;
    private PushEvaluatorPromptCompiler compiler;
    private PushEvaluatorPromptVersionService service;
    private StoredEvaluatorPromptVersion storedV1;
    private byte[] encodedV1;

    @BeforeEach
    void setUp() {
        PushProjectScopeAuthorizer authorizer = mock(
                PushProjectScopeAuthorizer.class
        );
        PermissionDecisionService permissions = mock(
                PermissionDecisionService.class
        );
        versions = mock(PushEvaluatorPromptVersionPort.class);
        artifacts = mock(PushEvaluatorPromptArtifactPort.class);
        templates = mock(PushEvaluatorTemplatePort.class);
        when(authorizer.requireProjectAccess(PROJECT_ID))
                .thenReturn(Mono.just(identity()));
        when(permissions.require(PUSH_QUALITY_PROFILE_READ))
                .thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_PROMPT_EDIT))
                .thenReturn(Mono.empty());

        var contracts = new PushSemanticTaskContractRegistry(
                new PushSemanticRubricRegistry(),
                new PushSemanticOutputSchemaRegistry()
        );
        PushEvaluatorPromptLintValidator promptLint =
                new PushEvaluatorPromptLintValidator();
        compiler = new PushEvaluatorPromptCompiler(
                promptLint,
                contracts
        );
        service = new PushEvaluatorPromptVersionService(
                authorizer,
                permissions,
                versions,
                artifacts,
                compiler,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        service.setDefinitionCatalog(projectId -> Flux.just(
                evaluatorDefinition()
        ));
        service.setTemplatePort(templates);

        encodedV1 = compiler.encode(
                "Выполни только проверку TOV_FRIENDLY_TONE."
        );
        String digest = compiler.digest(encodedV1);
        StoredEvaluatorPromptArtifact artifact =
                new StoredEvaluatorPromptArtifact(
                        new PushEvaluatorPromptArtifactPort
                                .EvaluatorPromptArtifactCoordinate(
                                PROJECT_ID,
                                EVALUATOR_CODE,
                                ARTIFACT_1
                        ).locator(),
                        digest,
                        encodedV1.length
                );
        storedV1 = new StoredEvaluatorPromptVersion(
                PROJECT_ID,
                EVALUATOR_CODE,
                2,
                VERSION_1,
                1,
                null,
                ARTIFACT_1,
                artifact,
                compiler.protection(),
                PromptQualityState.NEEDS_CHECK,
                List.of(),
                modelBinding(),
                digest,
                true,
                "push-evaluator-seed",
                NOW
        );
        when(versions.findDefinition(PROJECT_ID, EVALUATOR_CODE))
                .thenReturn(Mono.just(promptDefinition()));
        when(versions.findHistory(PROJECT_ID, EVALUATOR_CODE))
                .thenReturn(Flux.just(storedV1));
        when(versions.findVersion(PROJECT_ID, EVALUATOR_CODE, VERSION_1))
                .thenReturn(Mono.just(storedV1));
        when(artifacts.read(storedV1.coordinate(), storedV1.storedArtifact()))
                .thenAnswer(ignored -> Mono.just(encodedV1.clone()));
    }

    @Test
    void historyContainsOnlyPersistedVersions() {
        PushEvaluatorSeedProvisioner seeds = mock(
                PushEvaluatorSeedProvisioner.class
        );
        when(seeds.ensure(PROJECT_ID)).thenReturn(Mono.error(
                new IllegalStateException("seed reconciliation unavailable")
        ));
        service.setSeedProvisioner(seeds);

        var history = service.history(PROJECT_ID, EVALUATOR_CODE).block();

        assertThat(history).isNotNull();
        assertThat(history.definitionRevision()).isEqualTo(2);
        assertThat(history.versions()).singleElement().satisfies(version -> {
            assertThat(version.evaluatorVersionId()).isEqualTo(VERSION_1);
            assertThat(version.version()).isEqualTo(1);
            assertThat(version.labels()).containsExactlyInAnyOrder(
                    PromptVersionLabel.LATEST,
                    PromptVersionLabel.PRODUCTION
            );
        });
        verify(seeds, never()).ensure(any());
    }

    @Test
    void historyAcceptsANumericRootWhoseLegacyBaseWasPurged() {
        StoredEvaluatorPromptVersion retainedRoot =
                new StoredEvaluatorPromptVersion(
                        PROJECT_ID,
                        EVALUATOR_CODE,
                        2,
                        VERSION_1,
                        10,
                        null,
                        ARTIFACT_1,
                        storedV1.storedArtifact(),
                        storedV1.protection(),
                        storedV1.qualityState(),
                        storedV1.lintIssues(),
                        storedV1.modelBinding(),
                        storedV1.modelConfiguration(),
                        storedV1.runtimeConfiguration(),
                        storedV1.requestFingerprint(),
                        true,
                        true,
                        storedV1.createdBy(),
                        storedV1.createdAt()
                );
        when(versions.findHistory(PROJECT_ID, EVALUATOR_CODE))
                .thenReturn(Flux.just(retainedRoot));

        var history = service.history(PROJECT_ID, EVALUATOR_CODE).block();

        assertThat(history).isNotNull();
        assertThat(history.versions()).singleElement().satisfies(version -> {
            assertThat(version.version()).isEqualTo(10);
            assertThat(version.baseVersionId()).isNull();
        });
    }

    @Test
    void readsOnlyTheExactStoredPrompt() {
        var view = service.prompt(
                PROJECT_ID,
                EVALUATOR_CODE,
                VERSION_1
        ).block();

        assertThat(view).isNotNull();
        assertThat(view.sourceTemplateVersionId()).isNull();
        assertThat(view.promptTemplate())
                .isEqualTo("Выполни только проверку TOV_FRIENDLY_TONE.");
        assertThat(view.version()).isEqualTo(1);
    }

    @Test
    void doesNotResolveAnUnstoredPackagedIdentity() {
        UUID unknown = UUID.fromString(
                "20000000-0000-0000-0000-000000000099"
        );
        when(versions.findVersion(PROJECT_ID, EVALUATOR_CODE, unknown))
                .thenReturn(Mono.empty());

        assertThatThrownBy(() -> service.prompt(
                PROJECT_ID,
                EVALUATOR_CODE,
                unknown
        ).block())
                .isInstanceOf(PushQualityFailure.class)
                .hasMessage("PUSH_EVALUATOR_VERSION_NOT_FOUND");
        verify(artifacts, never()).read(any(), any());
    }

    @Test
    void storesTheNextVersionFromTheExactPersistedBase() {
        String changed = "Проверь дружелюбный тон отдельным вызовом модели.";
        byte[] changedBytes = compiler.encode(changed);
        String changedDigest = compiler.digest(changedBytes);
        UUID version2 = UUID.fromString(
                "20000000-0000-0000-0000-000000000002"
        );
        UUID artifact2 = UUID.fromString(
                "30000000-0000-0000-0000-000000000002"
        );
        EvaluatorPromptArtifactReservation reservation =
                new EvaluatorPromptArtifactReservation(
                        PROJECT_ID,
                        EVALUATOR_CODE,
                        2,
                        VERSION_1,
                        VERSION_1,
                        2,
                        version2,
                        artifact2,
                        UUID.fromString(
                                "40000000-0000-0000-0000-000000000002"
                        ),
                        changedDigest,
                        changedBytes.length
                );
        StoredEvaluatorPromptArtifact artifact =
                new StoredEvaluatorPromptArtifact(
                        reservation.coordinate().locator(),
                        changedDigest,
                        changedBytes.length
                );
        when(versions.findIdempotentUpdate(any())).thenReturn(Mono.empty());
        when(versions.reserve(any())).thenReturn(Mono.just(reservation));
        when(artifacts.store(any(), any())).thenReturn(Mono.just(artifact));
        when(versions.publish(any())).thenAnswer(invocation -> {
            PublishEvaluatorPromptVersionCommand command =
                    invocation.getArgument(0);
            return Mono.just(new StoredEvaluatorPromptVersion(
                    PROJECT_ID,
                    EVALUATOR_CODE,
                    3,
                    version2,
                    2,
                    VERSION_1,
                    artifact2,
                    artifact,
                    command.protection(),
                    PromptQualityState.NEEDS_CHECK,
                    command.lintIssues(),
                    command.modelBinding(),
                    command.modelConfiguration(),
                    command.runtimeConfiguration(),
                    command.requestFingerprint(),
                    true,
                    false,
                    "user-id",
                    NOW
            ));
        });
        when(artifacts.read(any(), any()))
                .thenAnswer(ignored -> Mono.just(changedBytes.clone()));

        var view = service.update(
                PROJECT_ID,
                EVALUATOR_CODE,
                VERSION_1,
                "\"push-evaluator-TOV_FRIENDLY_TONE-2\"",
                "stored-evaluator-update-1",
                changed,
                modelBinding()
        ).block();

        assertThat(view).isNotNull();
        assertThat(view.evaluatorVersionId()).isEqualTo(version2);
        assertThat(view.promptTemplate()).isEqualTo(changed);
        ArgumentCaptor<PushEvaluatorPromptVersionPort
                .ReserveEvaluatorPromptArtifactCommand> command =
                ArgumentCaptor.forClass(PushEvaluatorPromptVersionPort
                        .ReserveEvaluatorPromptArtifactCommand.class);
        verify(versions).reserve(command.capture());
        assertThat(command.getValue().baseVersionId()).isEqualTo(VERSION_1);
        assertThat(command.getValue().expectedDefinitionRevision())
                .isEqualTo(2);
    }

    @Test
    void importsOneExactProductionTemplateAsANewImmutableProjectVersion() {
        PushEvaluatorSeedProvisioner seeds = mock(
                PushEvaluatorSeedProvisioner.class
        );
        when(seeds.ensure(PROJECT_ID)).thenReturn(Mono.error(
                new IllegalStateException("seed reconciliation unavailable")
        ));
        service.setSeedProvisioner(seeds);
        UUID templateVersionId = UUID.fromString(
                "50000000-0000-0000-0000-000000000006"
        );
        UUID version2 = UUID.fromString(
                "20000000-0000-0000-0000-000000000006"
        );
        UUID artifact2 = UUID.fromString(
                "30000000-0000-0000-0000-000000000006"
        );
        String importedPrompt =
                "Проверь дружелюбность {{title}} и {{description}}.";
        byte[] plaintext = compiler.encode(importedPrompt);
        String digest = compiler.digest(plaintext);
        StoredTemplateDefinition templateDefinition = mock(
                StoredTemplateDefinition.class
        );
        StoredTemplateVersion template = mock(StoredTemplateVersion.class);
        TemplateContent templateContent = mock(TemplateContent.class);
        when(template.definition()).thenReturn(templateDefinition);
        when(template.content()).thenReturn(templateContent);
        when(templateContent.requiredReferenceTypes()).thenReturn(Set.of());
        when(templateDefinition.familyCode()).thenReturn("STYLE");
        when(templateDefinition.lifecycleState())
                .thenReturn(LifecycleState.ACTIVE);
        when(template.versionId()).thenReturn(templateVersionId);
        when(template.production()).thenReturn(true);
        when(template.compiledPrompt()).thenReturn(importedPrompt);
        when(template.modelConfiguration())
                .thenReturn(ModelConfiguration.DEFAULT);
        when(template.runtimeConfiguration())
                .thenReturn(RuntimeConfiguration.DEFAULT_LLM);
        when(templates.findVersion(EVALUATOR_CODE, templateVersionId))
                .thenReturn(Mono.just(template));

        EvaluatorPromptArtifactReservation reservation =
                new EvaluatorPromptArtifactReservation(
                        PROJECT_ID,
                        EVALUATOR_CODE,
                        2,
                        VERSION_1,
                        VERSION_1,
                        2,
                        version2,
                        artifact2,
                        UUID.fromString(
                                "40000000-0000-0000-0000-000000000006"
                        ),
                        digest,
                        plaintext.length
                );
        StoredEvaluatorPromptArtifact artifact =
                new StoredEvaluatorPromptArtifact(
                        reservation.coordinate().locator(),
                        digest,
                        plaintext.length
                );
        when(versions.findIdempotentUpdate(any())).thenReturn(Mono.empty());
        when(versions.reserve(any())).thenReturn(Mono.just(reservation));
        when(artifacts.store(any(), any())).thenReturn(Mono.just(artifact));
        when(versions.publish(any())).thenAnswer(invocation -> {
            PublishEvaluatorPromptVersionCommand command =
                    invocation.getArgument(0);
            return Mono.just(new StoredEvaluatorPromptVersion(
                    PROJECT_ID,
                    EVALUATOR_CODE,
                    3,
                    version2,
                    2,
                    VERSION_1,
                    command.sourceTemplateVersionId(),
                    artifact2,
                    artifact,
                    command.protection(),
                    PromptQualityState.NEEDS_CHECK,
                    command.lintIssues(),
                    command.modelBinding(),
                    command.modelConfiguration(),
                    command.runtimeConfiguration(),
                    command.requestFingerprint(),
                    true,
                    false,
                    "user-id",
                    NOW
            ));
        });
        when(artifacts.read(reservation.coordinate(), artifact))
                .thenAnswer(ignored -> Mono.just(plaintext.clone()));

        var imported = service.importTemplateVersion(
                PROJECT_ID,
                EVALUATOR_CODE,
                templateVersionId,
                VERSION_1,
                "\"push-evaluator-TOV_FRIENDLY_TONE-2\"",
                "template-import-version-006"
        ).block();

        assertThat(imported).isNotNull();
        assertThat(imported.evaluatorVersionId()).isEqualTo(version2);
        assertThat(imported.baseVersionId()).isEqualTo(VERSION_1);
        assertThat(imported.sourceTemplateVersionId())
                .isEqualTo(templateVersionId);
        assertThat(imported.promptTemplate()).isEqualTo(importedPrompt);
        ArgumentCaptor<PublishEvaluatorPromptVersionCommand> command =
                ArgumentCaptor.forClass(
                        PublishEvaluatorPromptVersionCommand.class
                );
        verify(versions).publish(command.capture());
        assertThat(command.getValue().sourceTemplateVersionId())
                .isEqualTo(templateVersionId);
        assertThat(command.getValue().modelBinding()).isEqualTo(modelBinding());
        verify(artifacts, never()).read(
                storedV1.coordinate(),
                storedV1.storedArtifact()
        );
        verify(seeds, never()).ensure(any());
    }

    @Test
    void rejectsANonProductionTemplateBeforeCreatingAProjectVersion() {
        UUID templateVersionId = UUID.fromString(
                "50000000-0000-0000-0000-000000000007"
        );
        StoredTemplateDefinition definition = mock(
                StoredTemplateDefinition.class
        );
        StoredTemplateVersion template = mock(StoredTemplateVersion.class);
        when(template.definition()).thenReturn(definition);
        when(definition.familyCode()).thenReturn("STYLE");
        when(definition.lifecycleState()).thenReturn(LifecycleState.ACTIVE);
        when(template.versionId()).thenReturn(templateVersionId);
        when(template.production()).thenReturn(false);
        when(templates.findVersion(EVALUATOR_CODE, templateVersionId))
                .thenReturn(Mono.just(template));

        assertThatThrownBy(() -> service.importTemplateVersion(
                PROJECT_ID,
                EVALUATOR_CODE,
                templateVersionId,
                VERSION_1,
                "\"push-evaluator-TOV_FRIENDLY_TONE-2\"",
                "template-import-version-007"
        ).block())
                .isInstanceOf(PushQualityFailure.class)
                .hasMessage("PUSH_EVALUATOR_TEMPLATE_NOT_PRODUCTION");
        verify(versions, never()).reserve(any());
    }

    @Test
    void rejectsATemplateFromAnotherFamilyBeforeCreatingAProjectVersion() {
        UUID templateVersionId = UUID.fromString(
                "50000000-0000-0000-0000-000000000008"
        );
        StoredTemplateDefinition definition = mock(
                StoredTemplateDefinition.class
        );
        StoredTemplateVersion template = mock(StoredTemplateVersion.class);
        when(template.definition()).thenReturn(definition);
        when(definition.familyCode()).thenReturn("LEGAL");
        when(definition.lifecycleState()).thenReturn(LifecycleState.ACTIVE);
        when(template.versionId()).thenReturn(templateVersionId);
        when(template.production()).thenReturn(true);
        when(templates.findVersion(EVALUATOR_CODE, templateVersionId))
                .thenReturn(Mono.just(template));

        assertThatThrownBy(() -> service.importTemplateVersion(
                PROJECT_ID,
                EVALUATOR_CODE,
                templateVersionId,
                VERSION_1,
                "\"push-evaluator-TOV_FRIENDLY_TONE-2\"",
                "template-import-version-008"
        ).block())
                .isInstanceOf(PushQualityFailure.class)
                .hasMessage("PUSH_EVALUATOR_TEMPLATE_FAMILY_MISMATCH");
        verify(versions, never()).reserve(any());
    }

    @Test
    void createsFirstVisibleVersionForUnknownCustomFamilyWithoutFallback() {
        String promptTemplate = "Проверь {{title}} и {{description}}.";
        byte[] plaintext = compiler.encode(promptTemplate);
        String digest = compiler.digest(plaintext);
        UUID versionId = UUID.fromString(
                "20000000-0000-0000-0000-000000000010"
        );
        UUID artifactId = UUID.fromString(
                "30000000-0000-0000-0000-000000000010"
        );
        EvaluatorPromptArtifactReservation reservation =
                new EvaluatorPromptArtifactReservation(
                        PROJECT_ID,
                        EVALUATOR_CODE,
                        1,
                        null,
                        null,
                        1,
                        versionId,
                        artifactId,
                        UUID.fromString(
                                "40000000-0000-0000-0000-000000000010"
                        ),
                        digest,
                        plaintext.length
                );
        StoredEvaluatorPromptArtifact artifact =
                new StoredEvaluatorPromptArtifact(
                        reservation.coordinate().locator(),
                        digest,
                        plaintext.length
                );
        StoredEvaluatorDefinition custom = new StoredEvaluatorDefinition(
                PROJECT_ID,
                EVALUATOR_CODE,
                "CUSTOM_FAMILY",
                OwnershipKind.PROJECT,
                LifecycleState.DRAFT,
                null,
                "Custom",
                "Custom evaluator",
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
        service.setDefinitionCatalog(projectId -> Flux.just(custom));
        when(versions.findDefinition(PROJECT_ID, EVALUATOR_CODE))
                .thenReturn(
                        Mono.empty(),
                        Mono.just(new StoredEvaluatorPromptDefinition(
                                PROJECT_ID,
                                EVALUATOR_CODE,
                                "CUSTOM_FAMILY",
                                SemanticTaskType
                                        .CONFIGURABLE_EVALUATOR_EXECUTE,
                                2,
                                versionId,
                                versionId,
                                "user-id",
                                NOW,
                                "user-id",
                                NOW
                        ))
                );
        when(versions.findCurrent(PROJECT_ID, EVALUATOR_CODE))
                .thenReturn(Mono.empty());
        when(versions.findIdempotentUpdate(any())).thenReturn(Mono.empty());
        when(versions.reserve(any())).thenReturn(Mono.just(reservation));
        when(artifacts.store(any(), any())).thenReturn(Mono.just(artifact));
        when(versions.publish(any())).thenAnswer(invocation -> {
            PublishEvaluatorPromptVersionCommand command =
                    invocation.getArgument(0);
            return Mono.just(new StoredEvaluatorPromptVersion(
                    PROJECT_ID,
                    EVALUATOR_CODE,
                    2,
                    versionId,
                    1,
                    null,
                    artifactId,
                    artifact,
                    command.protection(),
                    PromptQualityState.NEEDS_CHECK,
                    command.lintIssues(),
                    command.modelBinding(),
                    command.modelConfiguration(),
                    command.runtimeConfiguration(),
                    command.requestFingerprint(),
                    true,
                    true,
                    "user-id",
                    NOW
            ));
        });
        when(artifacts.read(any(), any()))
                .thenAnswer(ignored -> Mono.just(plaintext.clone()));

        var created = service.createInitial(
                PROJECT_ID,
                EVALUATOR_CODE,
                "\"push-evaluator-definition-TOV_FRIENDLY_TONE-1\"",
                "initial-prompt-version-001",
                promptTemplate,
                modelBinding(),
                ModelConfiguration.DEFAULT,
                RuntimeConfiguration.DEFAULT_LLM
        ).block();

        assertThat(created).isNotNull();
        assertThat(created.familyCode()).isEqualTo("CUSTOM_FAMILY");
        assertThat(created.promptTemplate()).isEqualTo(promptTemplate);
        ArgumentCaptor<PushEvaluatorPromptVersionPort
                .ReserveEvaluatorPromptArtifactCommand> command =
                ArgumentCaptor.forClass(PushEvaluatorPromptVersionPort
                        .ReserveEvaluatorPromptArtifactCommand.class);
        verify(versions).reserve(command.capture());
        assertThat(command.getValue().familyCode())
                .isEqualTo("CUSTOM_FAMILY");
        assertThat(command.getValue().baseVersionId()).isNull();
        assertThat(command.getValue().expectedDefinitionRevision())
                .isEqualTo(1);
    }

    private static StoredEvaluatorDefinition evaluatorDefinition() {
        return new StoredEvaluatorDefinition(
                PROJECT_ID,
                EVALUATOR_CODE,
                "STYLE",
                OwnershipKind.PACKAGED,
                LifecycleState.ACTIVE,
                null,
                "Дружелюбный тон",
                "Проверяет дружелюбность сообщения.",
                1,
                false,
                false,
                "push-evaluator-seed",
                NOW,
                "push-evaluator-seed",
                NOW,
                null,
                null,
                null
        );
    }

    private static StoredEvaluatorPromptDefinition promptDefinition() {
        return new StoredEvaluatorPromptDefinition(
                PROJECT_ID,
                EVALUATOR_CODE,
                "STYLE",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                2,
                VERSION_1,
                VERSION_1,
                "push-evaluator-seed",
                NOW,
                "push-evaluator-seed",
                NOW
        );
    }

    private ModelBinding modelBinding() {
        return new ModelBinding(
                ModelBindingMode.PROJECT_DEFAULT,
                null,
                compiler.protection().modelBindingVersion()
        );
    }

    private static RequestIdentity identity() {
        return RequestIdentity.authenticated(
                "user@example.test",
                "user-id",
                List.of(),
                List.of(PUSH_QUALITY_PROFILE_READ, PUSH_QUALITY_PROMPT_EDIT),
                List.of(PROJECT_ID.toString()),
                List.of()
        );
    }
}
