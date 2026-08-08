package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .PublishEvaluatorPromptVersionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .ReserveEvaluatorPromptArtifactCommand;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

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
    private static final Set<String> DEFERRED_EVALUATORS = Set.of(
            "TOV_SUBTITLE_LENGTH_STANDARD",
            "TOV_EMOJI_DEVICE_COMPATIBILITY",
            "TOV_COUNTRY_CONTEXT",
            "TOV_HEALTH_FACT_GROUNDING",
            "TOV_CULTURAL_REFERENCE_FREQUENCY",
            "TOV_DISPUTED_WORD"
    );

    @Test
    void seedCatalogKeepsDeferredEvaluatorsNonSelectableByData() {
        var catalog = new PushEvaluatorSeedCatalog(new ObjectMapper());

        assertThat(catalog.codes()).hasSize(51);
        assertThat(catalog.codes().stream()
                .filter(code -> catalog.require(code).lifecycleState()
                        == LifecycleState.ACTIVE))
                .hasSize(45);
        assertThat(catalog.codes().stream()
                .filter(code -> catalog.require(code).lifecycleState()
                        == LifecycleState.DRAFT))
                .containsExactlyInAnyOrderElementsOf(DEFERRED_EVALUATORS);
        assertThat(catalog.codes().stream()
                .filter(code -> catalog.require(code).lifecycleState()
                        != LifecycleState.ACTIVE))
                .hasSize(6);
    }

    @Test
    void materializesDefinitionsAndIndependentStoredPromptV1Records() {
        var definitions = mock(PushEvaluatorDefinitionPort.class);
        var versions = mock(PushEvaluatorPromptVersionPort.class);
        var artifacts = mock(PushEvaluatorPromptArtifactPort.class);
        var contracts = new PushSemanticTaskContractRegistry(
                new PushSemanticRubricRegistry(),
                new PushSemanticOutputSchemaRegistry()
        );
        ObjectMapper mapper = new ObjectMapper();
        var policies = new PushEvaluatorPolicyRegistry(mapper);
        var seedCatalog = new PushEvaluatorSeedCatalog(mapper);
        var cards = new PushSemanticRulePromptCardRegistry(
                mapper,
                seedCatalog,
                policies,
                contracts
        );
        var seedPromptSource = new PushProfilePromptCompiler(contracts);
        var compiler = new PushEvaluatorPromptCompiler(
                seedPromptSource,
                contracts
        );
        Map<String, String> plaintextByDigest = new ConcurrentHashMap<>();

        when(definitions.find(any(UUID.class), anyString()))
                .thenReturn(Mono.empty());
        when(definitions.create(any())).thenAnswer(invocation -> Mono.just(
                ((PushEvaluatorDefinitionPort.CreateDefinitionCommand)
                        invocation.getArgument(0)).definition()
        ));
        when(versions.findCurrent(any(UUID.class), anyString()))
                .thenReturn(Mono.empty());
        when(versions.findDefinition(any(UUID.class), anyString()))
                .thenReturn(Mono.empty());
        when(versions.reserve(any())).thenAnswer(invocation -> {
            ReserveEvaluatorPromptArtifactCommand command =
                    invocation.getArgument(0);
            return Mono.just(new PushEvaluatorPromptVersionPort
                    .EvaluatorPromptArtifactReservation(
                    command.projectId(),
                    command.evaluatorCode(),
                    1,
                    null,
                    null,
                    1,
                    UUID.randomUUID(),
                    command.artifactId(),
                    command.reservationToken(),
                    command.promptDigest(),
                    command.promptBytes()
            ));
        });
        when(artifacts.store(any(), any())).thenAnswer(invocation -> {
            var coordinate = (PushEvaluatorPromptArtifactPort
                    .EvaluatorPromptArtifactCoordinate)
                    invocation.getArgument(0);
            byte[] plaintext = invocation.getArgument(1);
            String digest = compiler.digest(plaintext);
            plaintextByDigest.put(
                    digest,
                    new String(plaintext, StandardCharsets.UTF_8)
            );
            return Mono.just(new PushEvaluatorPromptArtifactPort
                    .StoredEvaluatorPromptArtifact(
                    coordinate.locator(),
                    digest,
                    plaintext.length
            ));
        });
        when(versions.publish(any())).thenReturn(Mono.just(mock(
                PushEvaluatorPromptVersionPort.StoredEvaluatorPromptVersion
                        .class
        )));

        var provisioner = new PushEvaluatorSeedProvisioner(
                cards,
                seedCatalog,
                definitions,
                versions,
                artifacts,
                compiler,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );

        provisioner.ensure(PROJECT_ID).block();
        provisioner.ensure(PROJECT_ID).block();

        int promptCount = cards.all().size();
        assertThat(promptCount).isEqualTo(51);
        int definitionCount = promptCount
                + PushPackagedEvaluatorRegistry.systemDefinitions().size();
        ArgumentCaptor<PushEvaluatorDefinitionPort.CreateDefinitionCommand>
                definitionCommands = ArgumentCaptor.forClass(
                PushEvaluatorDefinitionPort.CreateDefinitionCommand.class
        );
        verify(definitions, times(definitionCount)).create(
                definitionCommands.capture()
        );
        assertThat(definitionCommands.getAllValues().stream()
                .map(value -> value.definition().evaluatorCode())
                .filter(code -> code.startsWith("TOV_")))
                .containsExactlyInAnyOrderElementsOf(cards.codes());
        Map<String, LifecycleState> seededStates = definitionCommands
                .getAllValues().stream()
                .map(PushEvaluatorDefinitionPort.CreateDefinitionCommand
                        ::definition)
                .filter(value -> value.evaluatorCode().startsWith("TOV_"))
                .collect(Collectors.toUnmodifiableMap(
                        PushEvaluatorDefinitionPort.StoredEvaluatorDefinition
                                ::evaluatorCode,
                        PushEvaluatorDefinitionPort.StoredEvaluatorDefinition
                                ::lifecycleState
                ));
        assertThat(seededStates).hasSize(51);
        assertThat(seededStates.entrySet().stream()
                .filter(entry -> entry.getValue() == LifecycleState.ACTIVE))
                .hasSize(45);
        assertThat(seededStates.entrySet().stream()
                .filter(entry -> entry.getValue() == LifecycleState.DRAFT)
                .map(Map.Entry::getKey))
                .containsExactlyInAnyOrderElementsOf(DEFERRED_EVALUATORS);
        assertThat(seededStates).allSatisfy((code, state) -> assertThat(state)
                .isEqualTo(seedCatalog.require(code).lifecycleState()));

        ArgumentCaptor<ReserveEvaluatorPromptArtifactCommand> reservations =
                ArgumentCaptor.forClass(
                        ReserveEvaluatorPromptArtifactCommand.class
                );
        verify(versions, times(promptCount)).reserve(reservations.capture());
        assertThat(reservations.getAllValues())
                .extracting(ReserveEvaluatorPromptArtifactCommand
                        ::evaluatorCode)
                .doesNotHaveDuplicates();
        assertThat(reservations.getAllValues().stream()
                .filter(value -> value.evaluatorCode().startsWith("TOV_")))
                .allSatisfy(value -> {
                    assertThat(value.taskType()).isEqualTo(
                            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
                    );
                    assertThat(value.expectedDefinitionRevision())
                            .isEqualTo(1);
                    assertThat(value.baseVersionId()).isNull();
                    assertThat(plaintextByDigest.get(value.promptDigest()))
                            .contains(value.evaluatorCode());
                });
        assertThat(plaintextByDigest).hasSize(promptCount);
        Map<String, String> promptByCode = reservations.getAllValues()
                .stream()
                .collect(Collectors.toUnmodifiableMap(
                        ReserveEvaluatorPromptArtifactCommand::evaluatorCode,
                        value -> plaintextByDigest.get(value.promptDigest())
                ));
        assertThat(promptByCode.get("TOV_POLITE_YOU"))
                .contains("TOV_POLITE_YOU")
                .isNotEqualTo(promptByCode.get("TOV_RELATIVE_LENGTH"));
        assertThat(promptByCode.get("TOV_RELATIVE_LENGTH"))
                .contains("TOV_RELATIVE_LENGTH")
                .isNotEqualTo(promptByCode.get("TOV_FORMAT_FIT"));
        assertThat(promptByCode.get("TOV_FORMAT_FIT"))
                .contains("TOV_FORMAT_FIT");
        assertThat(promptByCode.get("TOV_TITLE_LENGTH"))
                .contains(
                        "не более 21 символа без эмодзи",
                        "не более 23 символов с эмодзи",
                        "верни VIOLATION",
                        "Верни COMPLIANT"
                )
                .doesNotContain(
                        "Заголовок пуша: 21 символ без эмодзи, 23 символа "
                                + "с эмодзи."
                );
        assertThat(promptByCode.get("TOV_FRIENDLY_TONE"))
                .contains(
                        "Эта бинарная проверка должна "
                                + "возвращать COMPLIANT"
                )
                .doesNotContain("This binary Friendly Tone rule");

        ArgumentCaptor<PublishEvaluatorPromptVersionCommand> publications =
                ArgumentCaptor.forClass(
                        PublishEvaluatorPromptVersionCommand.class
                );
        verify(versions, times(promptCount)).publish(publications.capture());
        assertThat(publications.getAllValues())
                .extracting(value -> value.reservation().evaluatorCode())
                .containsExactlyInAnyOrderElementsOf(cards.codes());
        assertThat(publications.getAllValues())
                .allSatisfy(value -> {
                    assertThat(value.reservation().version()).isEqualTo(1);
                    assertThat(value.reservation().baseVersionId()).isNull();
                });
        assertThat(publications.getAllValues())
                .allSatisfy(value -> assertThat(
                        value.runtimeConfiguration()
                ).isEqualTo(RuntimeConfiguration.DEFAULT_LLM));
    }
}
