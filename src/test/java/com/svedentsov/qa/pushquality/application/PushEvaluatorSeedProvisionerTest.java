package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptArtifactPort
    .StoredEvaluatorPromptArtifact;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
    .EvaluatorPromptArtifactReservation;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
    .PublishEvaluatorPromptVersionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
    .ReserveEvaluatorPromptArtifactCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort
    .StoredTemplateDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort
    .StoredTemplateVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
    .LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
    .MissingContextOutcome;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .RuntimeConfiguration;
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

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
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
import static org.mockito.Mockito.mock;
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
        StoredTemplateDefinition archived = definition(
            "QUALITY_TEMPLATE_ARCHIVED",
            LifecycleState.ARCHIVED,
            UUID.fromString("20000000-0000-0000-0000-000000000003")
        );
        Map<String, StoredTemplateVersion> production = Map.of(
            active.definition().evaluatorCode(), active,
            draft.definition().evaluatorCode(), draft
        );
        Map<String, String> plaintextByDigest = new ConcurrentHashMap<>();

        when(templates.listDefinitions()).thenReturn(Flux.just(
            active.definition(), draft.definition(), archived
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
                LifecycleState.DRAFT
            )
        );

        ArgumentCaptor<ReserveEvaluatorPromptArtifactCommand> reservations =
            ArgumentCaptor.forClass(
                ReserveEvaluatorPromptArtifactCommand.class
            );
        verify(versions, times(production.size()))
            .reserve(reservations.capture());
        assertThat(reservations.getAllValues())
            .extracting(ReserveEvaluatorPromptArtifactCommand
                ::evaluatorCode)
            .containsExactlyInAnyOrderElementsOf(production.keySet());
        assertThat(reservations.getAllValues()).allSatisfy(value ->
            assertThat(plaintextByDigest.get(value.promptDigest()))
                .contains(value.evaluatorCode())
        );

        ArgumentCaptor<PublishEvaluatorPromptVersionCommand> publications =
            ArgumentCaptor.forClass(
                PublishEvaluatorPromptVersionCommand.class
            );
        verify(versions, times(production.size()))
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

    private static StoredTemplateVersion template(
        PushEvaluatorTemplateRenderer renderer,
        String evaluatorCode,
        LifecycleState lifecycleState,
        UUID versionId,
        String violationCriterion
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
