package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
    .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
    .EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
    .Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
    .SemanticVersionSnapshot;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushProfileSemanticVersionPinsTest {

    @Test
    void versionTwoUsesAStableAggregateInsteadOfTheLegacyGlobalModel() {
        var first = binding(
            UUID.fromString("70000000-0000-0000-0000-000000000001"),
            2
        );
        var second = binding(
            UUID.fromString("70000000-0000-0000-0000-000000000002"),
            5
        );
        var firstManifest = manifest("a".repeat(64));
        var secondManifest = manifest("b".repeat(64));
        LinkedHashMap<String,
            PushSemanticResolvedInferenceManifest.Manifest> reverse =
            new LinkedHashMap<>();
        reverse.put(coordinate(second), secondManifest);
        reverse.put(coordinate(first), firstManifest);
        ProfileRuntimeSnapshot runtime = runtime(
            List.of(first, second),
            reverse
        );

        SemanticVersionSnapshot result =
            PushProfileSemanticVersionPins.rebase(
                PushProfileSemanticVersionPins.baseline(),
                runtime
            );

        assertThat(result.promptVersion()).isEqualTo(
            PushRowSemanticRuntimeService.INITIAL_PROMPT_SET_VERSION
        );
        assertThat(result.rubricVersion()).isEqualTo(
            com.svedentsov.qa.pushquality.domain
                .PushSemanticRubricContracts.REGISTRY_VERSION
        );
        assertThat(result.modelCapabilityProfileVersion()).isEqualTo(
            PushProfileSemanticVersionPins.PROFILE_VERSION
        );
        assertThat(result.modelFingerprint()).matches("[0-9a-f]{64}");
        assertThat(PushProfileSemanticVersionPins.rebase(
            PushProfileSemanticVersionPins.baseline(),
            runtime(List.of(first, second), Map.of(
                coordinate(first), firstManifest,
                coordinate(second), secondManifest
            ))
        )).isEqualTo(result);
        assertThat(PushProfileSemanticVersionPins.rebase(
            PushProfileSemanticVersionPins.baseline(),
            runtime(List.of(first, second), Map.of(
                coordinate(first), firstManifest,
                coordinate(second), manifest("c".repeat(64))
            ))
        ).modelFingerprint()).isNotEqualTo(result.modelFingerprint());
    }

    @Test
    void legacyRuntimeKeepsItsCapturedPins() {
        SemanticVersionSnapshot captured = new SemanticVersionSnapshot(
            "prompt-v1",
            "rubric-v1",
            PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,
            "d".repeat(64)
        );
        ProfileRuntimeSnapshot legacy = mock(ProfileRuntimeSnapshot.class);
        when(legacy.schemaVersion()).thenReturn(
            "push-profile-run-lineage-v1"
        );

        assertThat(PushProfileSemanticVersionPins.rebase(captured, legacy))
            .isSameAs(captured);
    }

    private static EvaluatorBinding binding(UUID versionId, int version) {
        EvaluatorBinding binding = mock(EvaluatorBinding.class);
        RuntimeConfiguration configuration = mock(
            RuntimeConfiguration.class
        );
        when(configuration.mechanism()).thenReturn(ExecutionMechanism.LLM);
        when(binding.evaluatorVersionId()).thenReturn(versionId);
        when(binding.evaluatorVersion()).thenReturn(version);
        when(binding.executionConfiguration()).thenReturn(configuration);
        return binding;
    }

    private static PushSemanticResolvedInferenceManifest.Manifest manifest(
        String digest
    ) {
        var manifest = mock(
            PushSemanticResolvedInferenceManifest.Manifest.class
        );
        when(manifest.manifestVersion()).thenReturn(
            PushSemanticResolvedInferenceManifest.OBSERVED_VERSION
        );
        when(manifest.runtimeObservation()).thenReturn(mock(
            PushSemanticResolvedInferenceManifest.RuntimeObservation.class
        ));
        when(manifest.manifestDigest()).thenReturn(digest);
        return manifest;
    }

    private static ProfileRuntimeSnapshot runtime(
        List<EvaluatorBinding> bindings,
        Map<String, PushSemanticResolvedInferenceManifest.Manifest> manifests
    ) {
        ProfileRuntimeSnapshot runtime = mock(ProfileRuntimeSnapshot.class);
        Publication publication = mock(Publication.class);
        when(runtime.schemaVersion()).thenReturn(
            "push-profile-run-lineage-v2"
        );
        when(runtime.evaluatorPublication()).thenReturn(publication);
        when(publication.bindings()).thenReturn(bindings);
        when(runtime.evaluatorInferenceManifests()).thenReturn(manifests);
        return runtime;
    }

    private static String coordinate(EvaluatorBinding binding) {
        return "evaluator-version:" + binding.evaluatorVersionId()
            + ":" + binding.evaluatorVersion();
    }
}
