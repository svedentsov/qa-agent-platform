package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.svedentsov.qa.pushquality.application.PushEvaluatorDiagnosticFixture.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PushEvaluatorSavedVersionMaterialFactoryTest {
    private final PushEvaluatorDiagnosticFixture fixture = new PushEvaluatorDiagnosticFixture();

    @Test void historicalBindingDigestDoesNotInvalidateIdenticalSavedDependencies() {
        var expected = fixture.material();
        var binding = expected.bindings().getFirst();
        var historical = new com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding(
            binding.evaluatorCode(), binding.familyCode(), binding.taskType(), binding.evaluatorVersionId(),
            binding.evaluatorVersion(), "b".repeat(64), binding.promptVersion(), binding.promptDigest(),
            binding.executionConfiguration());
        var canonical = fixture.factory.freezeBinding(PROJECT, fixture.version, historical).block();
        assertThat(canonical).isEqualTo(expected);
        assertThat(historical.definitionDigest()).isEqualTo("b".repeat(64));
    }

    @Test void historicalBindingRuntimeMismatchCannotBeNormalizedAway() {
        var binding = fixture.material().bindings().getFirst();
        var historical = new com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding(
            binding.evaluatorCode(), binding.familyCode(), binding.taskType(), binding.evaluatorVersionId(),
            binding.evaluatorVersion(), binding.definitionDigest(), binding.promptVersion(), binding.promptDigest(),
            RuntimeConfiguration.DEFAULT_DETERMINISTIC);
        assertThatThrownBy(() -> fixture.factory.freezeBinding(PROJECT, fixture.version, historical).block())
            .hasMessage("Exact evaluator runtime changed");
        assertThatThrownBy(() -> fixture.factory.freezeExecutionBinding(PROJECT, fixture.version, historical).block())
            .hasMessage("Exact evaluator runtime changed");
    }

    @Test void executionAdmissionPreservesThePublicationBindingInsteadOfTheComparisonIdentity() {
        var canonical = fixture.material();
        var binding = canonical.bindings().getFirst();
        var publicationBinding = new com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding(
            binding.evaluatorCode(), binding.familyCode(), binding.taskType(), binding.evaluatorVersionId(),
            binding.evaluatorVersion(), "b".repeat(64), binding.promptVersion(), binding.promptDigest(),
            binding.executionConfiguration());
        var execution = fixture.factory.freezeExecutionBinding(PROJECT, fixture.version, publicationBinding).block();
        assertThat(execution.bindings()).containsExactly(publicationBinding);
        assertThat(execution.promptLineage()).isEqualTo(fixture.lineage.capture(PROJECT, List.of(publicationBinding)).block());
        assertThat(PushEvaluatorTestDependencies.materialFingerprint(execution))
            .isNotEqualTo(PushEvaluatorTestDependencies.materialFingerprint(canonical));
        assertThat(fixture.lineage.resolveInstruction(PROJECT, execution, CODE).block().modelConfiguration())
            .isEqualTo(fixture.version.modelConfiguration());
    }

    @Test void historicalBindingPreservesExactReferenceEntrySelection() {
        var type = ReferenceType.values()[0];
        when(fixture.content.requiredReferenceTypes()).thenReturn(Set.of(type));
        var expected = fixture.factory.freeze(PROJECT, fixture.version,
            Map.of(type, id(71)), Map.of(type, List.of(id(72)))).block();
        assertThat(fixture.factory.freezeBinding(PROJECT, fixture.version, expected.bindings().getFirst()).block())
            .isEqualTo(expected);
    }

    @Test void historicalPromptIdentityCannotBeReplacedByCurrentSavedPrompt() {
        var binding = fixture.material().bindings().getFirst();
        var historical = new com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding(
            binding.evaluatorCode(), binding.familyCode(), binding.taskType(), binding.evaluatorVersionId(),
            binding.evaluatorVersion(), binding.definitionDigest(), "different-prompt-version", binding.promptDigest(),
            binding.executionConfiguration());
        assertThatThrownBy(() -> fixture.factory.freezeBinding(PROJECT, fixture.version, historical).block())
            .hasMessage("Exact evaluator prompt version changed");
    }

    @Test void freezesExactSavedPromptModelAndVersionWithoutAnyPublication() throws Exception {
        var material = fixture.material();
        var binding = material.bindings().getFirst();
        assertThat(binding.evaluatorVersionId()).isEqualTo(VERSION);
        assertThat(binding.definitionDigest()).isEqualTo(fixture.version.contentDigest());
        var instruction = fixture.lineage.resolveInstruction(PROJECT, material, CODE).block();
        assertThat(instruction.rawInstruction()).isEqualTo(PROMPT);
        assertThat(instruction.modelConfiguration()).isEqualTo(fixture.version.modelConfiguration());
        String json = new ObjectMapper().writeValueAsString(material);
        assertThat(json).doesNotContain("profileId", "publicationId", "rawInstruction", PROMPT, "approvalId");
    }

    @Test void metadataRenameDoesNotChangeSameSavedVersionIdentity() {
        var first = fixture.material();
        when(fixture.definition.definitionRevision()).thenReturn(900L);
        when(fixture.definition.label()).thenReturn("Новое название");
        when(fixture.definition.description()).thenReturn("Новое описание");
        assertThat(fixture.material()).isEqualTo(first);
        verify(fixture.definition, never()).definitionRevision();
        verify(fixture.definition, never()).label();
        verify(fixture.definition, never()).description();
    }

    @Test void deterministicVersionKeepsExactArtifactIntegrityWithoutSemanticInstruction() {
        when(fixture.version.runtimeConfiguration()).thenReturn(RuntimeConfiguration.DEFAULT_DETERMINISTIC);
        var material = fixture.material();
        assertThat(material.promptLineage().semanticMaterialRequired()).isFalse();
        verify(fixture.catalog).findVersion(CODE, VERSION);
    }

    @Test void freezeIsColdAndExactVersionDisappearanceHasNoDefaultFallback() {
        var pending = fixture.factory.freeze(PROJECT, fixture.version, Map.of(), Map.of());
        verifyNoInteractions(fixture.catalog);
        when(fixture.catalog.findVersion(CODE, VERSION)).thenReturn(Mono.empty());
        assertThatThrownBy(pending::block).hasMessageContaining("PUSH_GLOBAL_EVALUATOR_VERSION_NOT_FOUND");
        verify(fixture.catalog).findVersion(CODE, VERSION);
        verifyNoMoreInteractions(fixture.catalog);
    }

    @Test void mismatchedSavedPromptFailsBeforeLineageOrAnyOtherRead() {
        when(fixture.version.promptDigest()).thenReturn("b".repeat(64));
        assertThatThrownBy(fixture::material).hasMessage("Saved prompt digest changed");
        verifyNoInteractions(fixture.catalog);
    }

    @Test void requiresExactReferenceKeysAndPinsEntrySelection() {
        var type = ReferenceType.values()[0];
        when(fixture.content.requiredReferenceTypes()).thenReturn(Set.of(type));
        assertThatThrownBy(fixture::material).hasMessage("PROFILE_EVALUATOR_REFERENCE_BINDINGS_INCOMPLETE");
        var material = fixture.factory.freeze(PROJECT, fixture.version, Map.of(type, id(71)), Map.of(type, List.of(id(72)))).block();
        assertThat(material.bindings().getFirst().executionConfiguration().inputs()).anySatisfy(input -> {
            assertThat(input.referenceType()).isEqualTo(type);
            assertThat(input.referenceVersionId()).isEqualTo(id(71));
            assertThat(input.referenceEntryIds()).containsExactly(id(72));
        });
        assertThatThrownBy(() -> fixture.factory.freeze(PROJECT, fixture.version,
            Map.of(type, id(71)), Map.of(ReferenceType.values()[1], List.of(id(72)))).block())
            .hasMessage("PROFILE_EVALUATOR_REFERENCE_ENTRY_BINDINGS_INCOMPLETE");
    }
}
