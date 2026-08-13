package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptArtifactPort
    .StoredEvaluatorPromptArtifact;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
    .EvaluatorPromptArtifactReservation;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
    .PublishEvaluatorPromptVersionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
    .MoveEvaluatorPromptProductionLabelCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
    .StoredEvaluatorPromptDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
    .StoredEvaluatorPromptVersion;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
    .ReserveEvaluatorPromptArtifactCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort
    .StoredTemplateDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort
    .StoredTemplateVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
    .LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
    .OwnershipKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
    .MissingContextOutcome;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ApplicabilityCondition;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ApplicabilityOperator;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ApplicabilityPolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .InputVariable;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .OutputConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ScoreAnchor;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ScoreDirection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ScoreScale;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ScoreScaleMode;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
    .ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts
    .PublishedProjectDictionaryVersion;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts
    .VersionStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts
    .MissingContextDecisions;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts
    .RendererConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts
    .TemplateContent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import static com.svedentsov.qa.pushquality.domain
    .PushEvaluatorTemplateContracts.CONTENT_VERSION;
import static com.svedentsov.qa.pushquality.domain
    .PushEvaluatorTemplateContracts.RENDERER_CONFIGURATION_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluatorSeedProvisionerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000001"
    );
    private static final Instant NOW =
        Instant.parse("2026-08-05T12:00:00Z");

    @Test
    void copiesOnlyPublishedDatabaseTemplatesWithExactProvenance() {
        var definitions = mock(PushEvaluatorDefinitionPort.class);
        var templates = mock(PushEvaluatorTemplatePort.class);
        var versions = mock(PushEvaluatorPromptVersionPort.class);
        var artifacts = mock(PushEvaluatorPromptArtifactPort.class);
        var dictionaries = mock(PushProjectDictionaryPort.class);
        var contracts = new PushSemanticTaskContractRegistry(
            new PushSemanticRubricRegistry(),
            new PushSemanticOutputSchemaRegistry()
        );
        var compiler = new PushEvaluatorPromptCompiler(
            new PushEvaluatorPromptLintValidator(),
            contracts
        );
        var renderer = new PushEvaluatorTemplateRenderer();
        StoredTemplateVersion active = template(
            renderer,
            "QUALITY_TEMPLATE_ACTIVE",
            LifecycleState.ACTIVE,
            UUID.fromString("20000000-0000-0000-0000-000000000001"),
            "явное нарушение активной проверки"
        );
        StoredTemplateVersion draft = template(
            renderer,
            "QUALITY_TEMPLATE_DRAFT",
            LifecycleState.DRAFT,
            UUID.fromString("20000000-0000-0000-0000-000000000002"),
            "явное нарушение черновой проверки"
        );
        StoredTemplateVersion referenceAware = template(
            renderer,
            "QUALITY_TEMPLATE_REFERENCE",
            LifecycleState.ACTIVE,
            UUID.fromString("20000000-0000-0000-0000-000000000004"),
            "проверка с обязательным справочником",
            Set.of(ReferenceType.LEGAL_REFERENCE)
        );
        StoredTemplateDefinition archived = definition(
            "QUALITY_TEMPLATE_ARCHIVED",
            LifecycleState.ARCHIVED,
            UUID.fromString("20000000-0000-0000-0000-000000000003")
        );
        Map<String, StoredTemplateVersion> production = Map.of(
            active.definition().evaluatorCode(), active,
            draft.definition().evaluatorCode(), draft,
            referenceAware.definition().evaluatorCode(), referenceAware
        );
        Map<String, String> plaintextByDigest = new ConcurrentHashMap<>();

        when(templates.listDefinitions()).thenReturn(Flux.just(
            active.definition(), draft.definition(),
            referenceAware.definition(), archived
        ));
        when(templates.findProduction(anyString())).thenAnswer(invocation ->
            Mono.justOrEmpty(production.get(invocation.getArgument(0))));
        when(definitions.find(any(UUID.class), anyString()))
            .thenReturn(Mono.empty());
        when(definitions.create(any())).thenAnswer(invocation -> Mono.just(
            ((PushEvaluatorDefinitionPort.CreateDefinitionCommand)
                invocation.getArgument(0)).definition()
        ));
        when(versions.findDefinition(any(UUID.class), anyString()))
            .thenReturn(Mono.empty());
        when(versions.findCurrent(any(UUID.class), anyString()))
            .thenReturn(Mono.empty());
        when(versions.reserve(any())).thenAnswer(invocation -> {
            ReserveEvaluatorPromptArtifactCommand command =
                invocation.getArgument(0);
            return Mono.just(new EvaluatorPromptArtifactReservation(
                command.projectId(),
                command.evaluatorCode(),
                command.expectedDefinitionRevision(),
                null,
                command.baseVersionId(),
                1,
                UUID.nameUUIDFromBytes(("project|" + command.evaluatorCode())
                    .getBytes(StandardCharsets.UTF_8)),
                command.artifactId(),
                command.reservationToken(),
                command.promptDigest(),
                command.promptBytes()
            ));
        });
        when(artifacts.store(any(), any())).thenAnswer(invocation -> {
            var coordinate = (PushEvaluatorPromptArtifactPort
                .EvaluatorPromptArtifactCoordinate) invocation
                .getArgument(0);
            byte[] plaintext = invocation.getArgument(1);
            String digest = compiler.digest(plaintext);
            plaintextByDigest.put(
                digest,
                new String(plaintext, StandardCharsets.UTF_8)
            );
            return Mono.just(new StoredEvaluatorPromptArtifact(
                coordinate.locator(), digest, plaintext.length
            ));
        });
        when(versions.publish(any())).thenReturn(Mono.just(mock(
            PushEvaluatorPromptVersionPort.StoredEvaluatorPromptVersion
                .class
        )));

        var provisioner = new PushEvaluatorSeedProvisioner(
            templates,
            definitions,
            versions,
            artifacts,
            dictionaries,
            compiler,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );

        provisioner.ensure(PROJECT_ID).block();
        provisioner.ensure(PROJECT_ID).block();

        ArgumentCaptor<PushEvaluatorDefinitionPort.CreateDefinitionCommand>
            definitionCommands = ArgumentCaptor.forClass(
            PushEvaluatorDefinitionPort.CreateDefinitionCommand.class
        );
        verify(definitions, times(
            production.size()
                + PushPackagedEvaluatorRegistry.systemDefinitions()
                .size()
        )).create(definitionCommands.capture());
        Map<String, LifecycleState> configurableStates = definitionCommands
            .getAllValues().stream()
            .map(PushEvaluatorDefinitionPort.CreateDefinitionCommand
                ::definition)
            .filter(value -> production.containsKey(
                value.evaluatorCode()
            ))
            .collect(Collectors.toUnmodifiableMap(
                PushEvaluatorDefinitionPort.StoredEvaluatorDefinition
                    ::evaluatorCode,
                PushEvaluatorDefinitionPort.StoredEvaluatorDefinition
                    ::lifecycleState
            ));
        assertThat(configurableStates).containsExactlyInAnyOrderEntriesOf(
            Map.of(
                active.definition().evaluatorCode(),
                LifecycleState.ACTIVE,
                draft.definition().evaluatorCode(),
                LifecycleState.DRAFT,
                referenceAware.definition().evaluatorCode(),
                LifecycleState.DRAFT
            )
        );

        ArgumentCaptor<ReserveEvaluatorPromptArtifactCommand> reservations =
            ArgumentCaptor.forClass(
                ReserveEvaluatorPromptArtifactCommand.class
            );
        verify(versions, times(production.size() - 1))
            .reserve(reservations.capture());
        assertThat(reservations.getAllValues())
            .extracting(ReserveEvaluatorPromptArtifactCommand
                ::evaluatorCode)
            .containsExactlyInAnyOrder(
                active.definition().evaluatorCode(),
                draft.definition().evaluatorCode()
            );
        assertThat(reservations.getAllValues()).allSatisfy(value ->
            assertThat(plaintextByDigest.get(value.promptDigest()))
                .contains(value.evaluatorCode())
        );

        ArgumentCaptor<PublishEvaluatorPromptVersionCommand> publications =
            ArgumentCaptor.forClass(
                PublishEvaluatorPromptVersionCommand.class
            );
        verify(versions, times(production.size() - 1))
            .publish(publications.capture());
        assertThat(publications.getAllValues()).allSatisfy(value -> {
            StoredTemplateVersion source = production.get(
                value.reservation().evaluatorCode()
            );
            assertThat(value.sourceTemplateVersionId())
                .isEqualTo(source.versionId());
            assertThat(value.modelConfiguration())
                .isEqualTo(source.modelConfiguration());
            assertThat(value.runtimeConfiguration())
                .isEqualTo(source.runtimeConfiguration());
        });
        verify(templates, times(1)).listDefinitions();
    }

    @Test
    void appendsAndPromotesSuccessorWhenProductionTemplateChanges() {
        var definitions = mock(PushEvaluatorDefinitionPort.class);
        var templates = mock(PushEvaluatorTemplatePort.class);
        var versions = mock(PushEvaluatorPromptVersionPort.class);
        var artifacts = mock(PushEvaluatorPromptArtifactPort.class);
        var dictionaries = mock(PushProjectDictionaryPort.class);
        var compiler = new PushEvaluatorPromptCompiler(
            new PushEvaluatorPromptLintValidator(),
            new PushSemanticTaskContractRegistry(
                new PushSemanticRubricRegistry(),
                new PushSemanticOutputSchemaRegistry()
            )
        );
        var renderer = new PushEvaluatorTemplateRenderer();
        UUID oldTemplateId = UUID.fromString(
            "30000000-0000-0000-0000-000000000001"
        );
        UUID newTemplateId = UUID.fromString(
            "30000000-0000-0000-0000-000000000002"
        );
        UUID oldEvaluatorVersionId = UUID.fromString(
            "40000000-0000-0000-0000-000000000001"
        );
        UUID successorVersionId = UUID.fromString(
            "40000000-0000-0000-0000-000000000002"
        );
        UUID unsafeProductionVersionId = UUID.fromString(
            "40000000-0000-0000-0000-000000000099"
        );
        UUID referenceVersionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000001"
        );
        StoredTemplateVersion nextTemplate = withRuntime(template(
            renderer,
            "QUALITY_TEMPLATE_ACTIVE",
            LifecycleState.ACTIVE,
            newTemplateId,
            "новый точный критерий",
            Set.of(ReferenceType.LEGAL_REFERENCE)
        ), numericRuntime());
        var storedDefinition = new PushEvaluatorDefinitionPort
            .StoredEvaluatorDefinition(
            PROJECT_ID,
            "QUALITY_TEMPLATE_ACTIVE",
            "CONTENT_QUALITY",
            OwnershipKind.PACKAGED,
            LifecycleState.DRAFT,
            null,
            "Хранимая проверка QUALITY_TEMPLATE_ACTIVE",
            "Определение загружено только из базы данных.",
            2,
            true,
            true,
            "seed",
            NOW,
            "seed",
            NOW,
            null,
            null,
            null
        );
        StoredEvaluatorPromptDefinition promptDefinition =
            new StoredEvaluatorPromptDefinition(
                PROJECT_ID,
                "QUALITY_TEMPLATE_ACTIVE",
                "CONTENT_QUALITY",
                com.svedentsov.qa.pushquality.domain
                    .PushSemanticRubricContracts.SemanticTaskType
                    .CONFIGURABLE_EVALUATOR_EXECUTE,
                2,
                oldEvaluatorVersionId,
                unsafeProductionVersionId,
                "seed",
                NOW,
                "seed",
                NOW
            );
        StoredEvaluatorPromptVersion current = mock(
            StoredEvaluatorPromptVersion.class
        );
        when(current.evaluatorVersionId()).thenReturn(oldEvaluatorVersionId);
        when(current.sourceTemplateVersionId()).thenReturn(oldTemplateId);
        when(current.production()).thenReturn(false);
        RuntimeConfiguration currentRuntime = runtimeWithReference(
            nextTemplate.runtimeConfiguration(),
            referenceVersionId
        );
        when(current.runtimeConfiguration()).thenReturn(currentRuntime);

        when(templates.listDefinitions()).thenReturn(Flux.just(
            nextTemplate.definition()
        ));
        when(templates.findProduction("QUALITY_TEMPLATE_ACTIVE"))
            .thenReturn(Mono.just(nextTemplate));
        when(definitions.find(any(UUID.class), anyString()))
            .thenAnswer(invocation -> "QUALITY_TEMPLATE_ACTIVE".equals(
                invocation.getArgument(1)
            ) ? Mono.just(PROJECT_ID.equals(invocation.getArgument(0))
                ? storedDefinition
                : withState(storedDefinition, LifecycleState.ACTIVE))
                : Mono.empty());
        when(definitions.create(any())).thenAnswer(invocation -> Mono.just(
            ((PushEvaluatorDefinitionPort.CreateDefinitionCommand)
                invocation.getArgument(0)).definition()
        ));
        when(definitions.makeDraft(any())).thenReturn(Mono.just(
            withState(storedDefinition, LifecycleState.DRAFT)
        ));
        when(definitions.activate(any())).thenReturn(Mono.just(
            withState(storedDefinition, LifecycleState.ACTIVE)
        ));
        when(versions.findDefinition(any(UUID.class), anyString()))
            .thenReturn(Mono.just(promptDefinition));
        when(versions.findCurrent(any(UUID.class), anyString()))
            .thenReturn(Mono.just(current));
        when(versions.reserve(any())).thenAnswer(invocation -> {
            ReserveEvaluatorPromptArtifactCommand command =
                invocation.getArgument(0);
            return Mono.just(new EvaluatorPromptArtifactReservation(
                command.projectId(),
                command.evaluatorCode(),
                command.expectedDefinitionRevision(),
                command.baseVersionId() == null
                    ? null : oldEvaluatorVersionId,
                command.baseVersionId(),
                command.baseVersionId() == null ? 1 : 2,
                successorVersionId,
                command.artifactId(),
                command.reservationToken(),
                command.promptDigest(),
                command.promptBytes()
            ));
        });
        when(artifacts.store(any(), any())).thenAnswer(invocation -> {
            var coordinate = (PushEvaluatorPromptArtifactPort
                .EvaluatorPromptArtifactCoordinate) invocation.getArgument(0);
            byte[] plaintext = invocation.getArgument(1);
            return Mono.just(new StoredEvaluatorPromptArtifact(
                coordinate.locator(),
                compiler.digest(plaintext),
                plaintext.length
            ));
        });
        when(versions.publish(any())).thenAnswer(invocation -> {
            PublishEvaluatorPromptVersionCommand command =
                invocation.getArgument(0);
            StoredEvaluatorPromptVersion published = mock(
                StoredEvaluatorPromptVersion.class
            );
            when(published.projectId()).thenReturn(PROJECT_ID);
            when(published.evaluatorCode()).thenReturn(
                "QUALITY_TEMPLATE_ACTIVE"
            );
            when(published.definitionRevision()).thenReturn(3L);
            when(published.evaluatorVersionId()).thenReturn(
                command.reservation().versionId()
            );
            return Mono.just(published);
        });
        when(versions.moveProductionLabel(any())).thenReturn(Mono.just(
            new StoredEvaluatorPromptDefinition(
                PROJECT_ID,
                "QUALITY_TEMPLATE_ACTIVE",
                "CONTENT_QUALITY",
                com.svedentsov.qa.pushquality.domain
                    .PushSemanticRubricContracts.SemanticTaskType
                    .CONFIGURABLE_EVALUATOR_EXECUTE,
                4,
                successorVersionId,
                successorVersionId,
                "seed",
                NOW,
                "seed",
                NOW
            )
        ));
        when(dictionaries.findPublished(
            PROJECT_ID,
            ReferenceType.LEGAL_REFERENCE,
            referenceVersionId
        )).thenReturn(Mono.just(new PublishedProjectDictionaryVersion(
            referenceVersionId,
            PROJECT_ID,
            ReferenceType.LEGAL_REFERENCE,
            3,
            VersionStatus.PUBLISHED,
            List.of(),
            "c".repeat(64),
            "editor",
            NOW
        )));

        var provisioner = new PushEvaluatorSeedProvisioner(
            templates,
            definitions,
            versions,
            artifacts,
            dictionaries,
            compiler,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
        provisioner.ensure(PROJECT_ID).block();

        ArgumentCaptor<ReserveEvaluatorPromptArtifactCommand> reservation =
            ArgumentCaptor.forClass(
                ReserveEvaluatorPromptArtifactCommand.class
            );
        verify(versions).reserve(reservation.capture());
        assertThat(reservation.getValue().expectedDefinitionRevision())
            .isEqualTo(2);
        assertThat(reservation.getValue().baseVersionId())
            .isEqualTo(oldEvaluatorVersionId);

        ArgumentCaptor<PublishEvaluatorPromptVersionCommand> publication =
            ArgumentCaptor.forClass(
                PublishEvaluatorPromptVersionCommand.class
            );
        verify(versions).publish(publication.capture());
        assertThat(publication.getValue().sourceTemplateVersionId())
            .isEqualTo(newTemplateId);
        assertThat(publication.getValue().requestFingerprint())
            .matches("[0-9a-f]{64}");
        assertThat(publication.getValue().runtimeConfiguration().inputs())
            .containsExactlyElementsOf(currentRuntime.inputs());
        assertThat(publication.getValue().runtimeConfiguration()
            .applicabilityPolicy()).isEqualTo(
                nextTemplate.runtimeConfiguration().applicabilityPolicy()
            );

        ArgumentCaptor<MoveEvaluatorPromptProductionLabelCommand> label =
            ArgumentCaptor.forClass(
                MoveEvaluatorPromptProductionLabelCommand.class
            );
        verify(versions).moveProductionLabel(label.capture());
        assertThat(label.getValue().expectedDefinitionRevision()).isEqualTo(3);
        assertThat(label.getValue().versionId()).isEqualTo(
            successorVersionId
        );

        UUID unsafeRelabelProject = UUID.fromString(
            "10000000-0000-0000-0000-000000000007"
        );
        when(current.sourceTemplateVersionId()).thenReturn(newTemplateId);
        when(current.production()).thenReturn(false);
        when(current.runtimeConfiguration()).thenReturn(
            nextTemplate.runtimeConfiguration()
        );
        var unsafeRelabelProvisioner = new PushEvaluatorSeedProvisioner(
            templates,
            definitions,
            versions,
            artifacts,
            dictionaries,
            compiler,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );

        unsafeRelabelProvisioner.ensure(unsafeRelabelProject).block();
        verify(versions, times(1)).reserve(any());
        verify(versions, times(1)).publish(any());
        verify(versions, times(1)).moveProductionLabel(any());

        UUID overrideProject = UUID.fromString(
            "10000000-0000-0000-0000-000000000002"
        );
        when(current.sourceTemplateVersionId()).thenReturn(null);
        when(current.runtimeConfiguration()).thenReturn(currentRuntime);
        when(dictionaries.findPublished(
            overrideProject,
            ReferenceType.LEGAL_REFERENCE,
            referenceVersionId
        )).thenReturn(Mono.just(publishedReference(
            overrideProject,
            referenceVersionId,
            ReferenceType.LEGAL_REFERENCE
        )));
        provisioner.ensure(overrideProject).block();

        verify(versions, times(1)).reserve(any());
        verify(versions, times(1)).publish(any());
        verify(versions, times(1)).moveProductionLabel(any());

        UUID incompleteProject = UUID.fromString(
            "10000000-0000-0000-0000-000000000003"
        );
        when(current.sourceTemplateVersionId()).thenReturn(oldTemplateId);
        when(current.runtimeConfiguration()).thenReturn(currentRuntime);
        when(dictionaries.findPublished(
            incompleteProject,
            ReferenceType.LEGAL_REFERENCE,
            referenceVersionId
        )).thenReturn(Mono.empty());
        var incompleteProvisioner = new PushEvaluatorSeedProvisioner(
            templates,
            definitions,
            versions,
            artifacts,
            dictionaries,
            compiler,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );

        incompleteProvisioner.ensure(incompleteProject).block();

        UUID missingPinProject = UUID.fromString(
            "10000000-0000-0000-0000-000000000004"
        );
        when(current.runtimeConfiguration()).thenReturn(
            nextTemplate.runtimeConfiguration()
        );
        var missingPinProvisioner = new PushEvaluatorSeedProvisioner(
            templates,
            definitions,
            versions,
            artifacts,
            dictionaries,
            compiler,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );

        missingPinProvisioner.ensure(missingPinProject).block();

        UUID partialProject = UUID.fromString(
            "10000000-0000-0000-0000-000000000005"
        );
        StoredTemplateVersion twoReferenceTemplate = template(
            renderer,
            "QUALITY_TEMPLATE_ACTIVE",
            LifecycleState.ACTIVE,
            UUID.fromString("30000000-0000-0000-0000-000000000003"),
            "критерий с двумя справочниками",
            Set.of(
                ReferenceType.LEGAL_REFERENCE,
                ReferenceType.PRODUCT_CATALOG
            )
        );
        when(templates.listDefinitions()).thenReturn(Flux.just(
            twoReferenceTemplate.definition()
        ));
        when(templates.findProduction("QUALITY_TEMPLATE_ACTIVE"))
            .thenReturn(Mono.just(twoReferenceTemplate));
        when(current.runtimeConfiguration()).thenReturn(currentRuntime);
        var partialProvisioner = new PushEvaluatorSeedProvisioner(
            templates,
            definitions,
            versions,
            artifacts,
            dictionaries,
            compiler,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );

        partialProvisioner.ensure(partialProject).block();

        UUID unreadableProject = UUID.fromString(
            "10000000-0000-0000-0000-000000000008"
        );
        when(templates.listDefinitions()).thenReturn(Flux.just(
            nextTemplate.definition()
        ));
        when(templates.findProduction("QUALITY_TEMPLATE_ACTIVE"))
            .thenReturn(Mono.just(nextTemplate));
        when(current.runtimeConfiguration()).thenReturn(currentRuntime);
        when(dictionaries.findPublished(
            unreadableProject,
            ReferenceType.LEGAL_REFERENCE,
            referenceVersionId
        )).thenReturn(Mono.error(new IllegalStateException(
            "Could not decrypt project dictionary"
        )));
        var unreadableProvisioner = new PushEvaluatorSeedProvisioner(
            templates,
            definitions,
            versions,
            artifacts,
            dictionaries,
            compiler,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );

        unreadableProvisioner.ensure(unreadableProject).block();

        UUID undeclaredProject = UUID.fromString(
            "10000000-0000-0000-0000-000000000006"
        );
        StoredTemplateVersion noReferenceTemplate = template(
            renderer,
            "QUALITY_TEMPLATE_ACTIVE",
            LifecycleState.ACTIVE,
            UUID.fromString("30000000-0000-0000-0000-000000000004"),
            "критерий без справочников"
        );
        when(templates.listDefinitions()).thenReturn(Flux.just(
            noReferenceTemplate.definition()
        ));
        when(templates.findProduction("QUALITY_TEMPLATE_ACTIVE"))
            .thenReturn(Mono.just(noReferenceTemplate));
        var undeclaredProvisioner = new PushEvaluatorSeedProvisioner(
            templates,
            definitions,
            versions,
            artifacts,
            dictionaries,
            compiler,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );

        undeclaredProvisioner.ensure(undeclaredProject).block();
        verify(versions, times(1)).reserve(any());
        verify(versions, times(1)).publish(any());
        verify(versions, times(1)).moveProductionLabel(any());
        verify(dictionaries, never()).findLatestPublished(
            any(UUID.class),
            eq(ReferenceType.LEGAL_REFERENCE)
        );
        ArgumentCaptor<PushEvaluatorDefinitionPort
            .ActivateDefinitionCommand> activation = ArgumentCaptor.forClass(
                PushEvaluatorDefinitionPort.ActivateDefinitionCommand.class
            );
        verify(definitions).activate(activation.capture());
        assertThat(activation.getValue().expectedRevision()).isEqualTo(2);
        assertThat(activation.getValue().evaluatorVersionId())
            .isEqualTo(successorVersionId);
        assertThat(activation.getValue().metadata().reason())
            .isEqualTo("REQUIRED_PROJECT_REFERENCES_RECONCILED");

        ArgumentCaptor<PushEvaluatorDefinitionPort
            .MakeDraftDefinitionCommand> quarantines =
            ArgumentCaptor.forClass(
                PushEvaluatorDefinitionPort
                    .MakeDraftDefinitionCommand.class
            );
        verify(definitions, times(6)).makeDraft(quarantines.capture());
        assertThat(quarantines.getAllValues())
            .extracting(PushEvaluatorDefinitionPort
                .MakeDraftDefinitionCommand::projectId)
            .contains(
                incompleteProject,
                missingPinProject,
                partialProject,
                unreadableProject
            );
    }

    private static PushEvaluatorDefinitionPort.StoredEvaluatorDefinition
    withState(
        PushEvaluatorDefinitionPort.StoredEvaluatorDefinition source,
        LifecycleState state
    ) {
        return new PushEvaluatorDefinitionPort.StoredEvaluatorDefinition(
            source.projectId(),
            source.evaluatorCode(),
            source.familyCode(),
            source.ownership(),
            state,
            null,
            source.label(),
            source.description(),
            source.definitionRevision() + 1,
            source.everBound(),
            source.everExecuted(),
            source.createdBy(),
            source.createdAt(),
            source.updatedBy(),
            source.updatedAt(),
            null,
            null,
            null
        );
    }

    private static StoredTemplateVersion withRuntime(
        StoredTemplateVersion source,
        RuntimeConfiguration runtimeConfiguration
    ) {
        return new StoredTemplateVersion(
            source.definition(),
            source.versionId(),
            source.version(),
            source.baseVersionId(),
            source.content(),
            source.compiledPrompt(),
            source.contentDigest(),
            source.promptDigest(),
            source.modelConfiguration(),
            runtimeConfiguration,
            source.lintIssues(),
            source.current(),
            source.production(),
            source.createdBy(),
            source.createdAt()
        );
    }

    private static PublishedProjectDictionaryVersion publishedReference(
        UUID projectId,
        UUID versionId,
        ReferenceType type
    ) {
        return new PublishedProjectDictionaryVersion(
            versionId,
            projectId,
            type,
            3,
            VersionStatus.PUBLISHED,
            List.of(),
            "c".repeat(64),
            "editor",
            NOW
        );
    }

    private static RuntimeConfiguration runtimeWithReference(
        RuntimeConfiguration source,
        UUID referenceVersionId
    ) {
        List<InputVariable> inputs = new java.util.ArrayList<>(
            source.inputs()
        );
        inputs.add(new InputVariable(
            "legal_reference",
            InputSource.PROJECT_REFERENCE,
            true,
            ReferenceType.LEGAL_REFERENCE,
            referenceVersionId
        ));
        return new RuntimeConfiguration(
            source.configurationVersion(),
            ExecutionMechanism.LLM,
            inputs,
            source.output(),
            source.failureAction(),
            source.applicabilityPolicy()
        );
    }

    private static RuntimeConfiguration numericRuntime() {
        return new RuntimeConfiguration(
            RuntimeConfiguration.NUMERIC_VERSION,
            ExecutionMechanism.LLM,
            RuntimeConfiguration.DEFAULT_LLM.inputs(),
            new OutputConfiguration(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                Set.of(),
                true,
                new ScoreScale(
                    ScoreScale.CURRENT_VERSION,
                    ScoreDirection.HIGHER_IS_BETTER,
                    ScoreScaleMode.CONTINUOUS,
                    List.of(),
                    List.of(
                        new ScoreAnchor(
                            BigDecimal.ZERO,
                            "Does not comply",
                            "The message does not meet the criterion"
                        ),
                        new ScoreAnchor(
                            new BigDecimal("0.5"),
                            "Partially complies",
                            "The message partially meets the criterion"
                        ),
                        new ScoreAnchor(
                            BigDecimal.ONE,
                            "Complies",
                            "The message fully meets the criterion"
                        )
                    )
                )
            ),
            FailureAction.MARK_FAILED,
            new ApplicabilityPolicy(
                ApplicabilityPolicy.VERSION,
                List.of(new ApplicabilityCondition(
                    "campaign_type",
                    ApplicabilityOperator.EQUALS,
                    List.of("PROMO")
                ))
            )
        );
    }

    private static StoredTemplateVersion template(
        PushEvaluatorTemplateRenderer renderer,
        String evaluatorCode,
        LifecycleState lifecycleState,
        UUID versionId,
        String violationCriterion
    ) {
        return template(
            renderer,
            evaluatorCode,
            lifecycleState,
            versionId,
            violationCriterion,
            Set.of()
        );
    }

    private static StoredTemplateVersion template(
        PushEvaluatorTemplateRenderer renderer,
        String evaluatorCode,
        LifecycleState lifecycleState,
        UUID versionId,
        String violationCriterion,
        Set<ReferenceType> requiredReferenceTypes
    ) {
        TemplateContent content = new TemplateContent(
            CONTENT_VERSION,
            "Проверь текст сообщения по одному видимому критерию.",
            List.of("Проверка применяется к title и description."),
            List.of(violationCriterion),
            List.of("Иначе верни COMPLIANT."),
            List.of(),
            List.of(),
            List.of(),
            requiredReferenceTypes,
            MissingContextOutcome.NO_CONTEXT_REQUIRED,
            List.of(),
            rendererConfiguration()
        );
        String prompt = renderer.render(evaluatorCode, content);
        return new StoredTemplateVersion(
            definition(evaluatorCode, lifecycleState, versionId),
            versionId,
            1,
            null,
            content,
            prompt,
            "a".repeat(64),
            "b".repeat(64),
            ModelConfiguration.DEFAULT,
            RuntimeConfiguration.DEFAULT_LLM,
            List.of(),
            true,
            true,
            "migration",
            NOW
        );
    }

    private static StoredTemplateDefinition definition(
        String evaluatorCode,
        LifecycleState lifecycleState,
        UUID versionId
    ) {
        return new StoredTemplateDefinition(
            evaluatorCode,
            "CONTENT_QUALITY",
            "Хранимая проверка " + evaluatorCode,
            "Определение загружено только из базы данных.",
            lifecycleState,
            2,
            versionId,
            versionId,
            "migration",
            NOW,
            "migration",
            NOW
        );
    }

    private static RendererConfiguration rendererConfiguration() {
        return new RendererConfiguration(
            RENDERER_CONFIGURATION_VERSION,
            "{{evaluatorCode}}\n{{objective}}\n{{applicability}}\n"
                + "{{violationCriteria}}\n{{compliantCriteria}}\n"
                + "{{exclusions}}\n{{exceptions}}\n"
                + "{{requiredContext}}\n{{missingContextDecision}}\n"
                + "{{examples}}",
            "[{{item}}]",
            "<empty>",
            "{{kind}}|{{title}}|{{description}}|{{context}}|"
                + "{{expectedOutcome}}|{{reasonCodes}}|{{evidence}}",
            "{{key}}={{value}}",
            "{{field}}={{exactExcerpt}}",
            new MissingContextDecisions(
                "NO_CONTEXT_REQUIRED",
                "NOT_APPLICABLE",
                "REVIEW",
                "REVIEW_FACT_CHECK",
                "DEFERRED"
            )
        );
    }
}
