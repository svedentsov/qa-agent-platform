package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushLlmProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticResolvedInferenceManifestTest {

    @Test
    void preservesEveryRecordedCapabilityOrderAndItsMetadataDigest() throws Exception {
        var mapper = new ObjectMapper();
        var observation = PushSemanticResolvedInferenceManifest.RuntimeObservation.capture(
            new PushSemanticRuntimeCapabilityPort.RuntimeFacts("0.18.3", "custom:latest",
                "sha256:" + "d".repeat(64), "custom-family", "14B", "Q4_K_M", 65_536,
                Set.of("completion", "tools", "thinking")));
        var orders = java.util.List.of(
            java.util.List.of("completion", "tools", "thinking"),
            java.util.List.of("completion", "thinking", "tools"),
            java.util.List.of("tools", "completion", "thinking"),
            java.util.List.of("tools", "thinking", "completion"),
            java.util.List.of("thinking", "completion", "tools"),
            java.util.List.of("thinking", "tools", "completion"));
        for (var order : orders) {
            com.fasterxml.jackson.databind.node.ObjectNode persisted = mapper.valueToTree(observation);
            persisted.set("capabilities", mapper.valueToTree(order));
            var restored = mapper.readValue(mapper.writeValueAsBytes(persisted),
                PushSemanticResolvedInferenceManifest.RuntimeObservation.class);
            assertThat(java.util.List.copyOf(restored.capabilities())).isEqualTo(order);
            assertThat(PushSemanticCanonicalTreeDigest.digest("persisted-metadata", restored))
                .isEqualTo(PushSemanticCanonicalTreeDigest.digest("persisted-metadata", persisted));
            assertThat(restored.fingerprint()).isEqualTo(observation.fingerprint());
            assertThatThrownBy(() -> restored.capabilities().add("changed"))
                .isInstanceOf(UnsupportedOperationException.class);
        }
    }

    @Test
    void canonicalizesNewObservationsBeforeAnyBatchIsWritten() throws Exception {
        var mapper = new ObjectMapper();
        var first = PushSemanticResolvedInferenceManifest.RuntimeObservation.capture(
            new PushSemanticRuntimeCapabilityPort.RuntimeFacts("0.18.3", "custom:latest",
                "sha256:" + "d".repeat(64), "custom-family", "14B", "Q4_K_M", 65_536,
                new java.util.LinkedHashSet<>(java.util.List.of("tools", "thinking", "completion"))));
        var second = PushSemanticResolvedInferenceManifest.RuntimeObservation.capture(
            new PushSemanticRuntimeCapabilityPort.RuntimeFacts("0.18.3", "custom:latest",
                "sha256:" + "d".repeat(64), "custom-family", "14B", "Q4_K_M", 65_536,
                new java.util.LinkedHashSet<>(java.util.List.of("completion", "thinking", "tools"))));
        assertThat(java.util.List.copyOf(first.capabilities()))
            .containsExactly("completion", "thinking", "tools");
        assertThat(mapper.valueToTree(first).equals(mapper.valueToTree(second))).isTrue();
    }

    @ParameterizedTest
    @EnumSource(SemanticTaskType.class)
    void resolvesActualVersionOwnedOptionsWithExplicitRuntimePin(SemanticTaskType task) {
        var configuration = new ModelConfiguration(new BigDecimal("0.35"), 1280);
        var manifest = PushSemanticResolvedInferenceManifest.resolve(task, configuration);
        assertThat(manifest.options()).isEqualTo(PushSemanticTaskRuntimePolicy.runtimeOptions(task, configuration));
        assertThat(manifest.options().temperature()).isEqualTo(0.35);
        assertThat(manifest.options().topK()).isEqualTo(1);
        assertThat(manifest.options().reasoningLevel().name()).isEqualTo("LOW");
        assertThat(manifest.maxOutputTokens()).isEqualTo(1280);
        assertThat(manifest.provider().name()).isEqualTo("OLLAMA");
        assertThat(manifest.modelName()).isEqualTo("gpt-oss:20b");
        assertThat(manifest.modelSource()).isEqualTo("PINNED_RUNTIME_POLICY");
        assertThat(manifest.providerTimeoutPolicyMillis()).isEqualTo(90_000);
        assertThat(manifest.projectDefaultModelRevision()).isNull();
        assertThat(manifest.projectDefaultModelRevisionStatus()).isEqualTo("NOT_USED_BY_PINNED_RUNTIME");
        assertThat(manifest.manifestDigest()).matches("[0-9a-f]{64}");
    }

    @Test
    void stableNamedManifestChangesWhenEffectiveOptionsOrTaskChange() throws Exception {
        var task = SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
        var baseline = PushSemanticResolvedInferenceManifest.resolve(task,
            new ModelConfiguration(new BigDecimal("0.3500"), 1280));
        assertThat(baseline).isEqualTo(PushSemanticResolvedInferenceManifest.resolve(task,
            new ModelConfiguration(new BigDecimal("0.35"), 1280)));
        assertThat(baseline.manifestDigest()).isNotEqualTo(PushSemanticResolvedInferenceManifest.resolve(task,
            new ModelConfiguration(new BigDecimal("0.36"), 1280)).manifestDigest());
        assertThat(baseline.manifestDigest()).isNotEqualTo(PushSemanticResolvedInferenceManifest.resolve(task,
            new ModelConfiguration(new BigDecimal("0.35"), 2048)).manifestDigest());
        assertThat(baseline.manifestDigest()).isNotEqualTo(PushSemanticResolvedInferenceManifest.resolve(
            SemanticTaskType.FINDING_VERIFY, new ModelConfiguration(new BigDecimal("0.35"), 1280)).manifestDigest());
        ObjectMapper mapper = new ObjectMapper();
        String json = mapper.writeValueAsString(baseline);
        assertThat(json).contains("\"runtimeObservation\":null");
        assertThat(mapper.readValue(json, PushSemanticResolvedInferenceManifest.Manifest.class)).isEqualTo(baseline);
        assertThatThrownBy(() -> mapper.readValue(json.replace("\"topK\":1", "\"topK\":0"),
            PushSemanticResolvedInferenceManifest.Manifest.class)).hasMessageContaining("digest mismatch");
    }

    @Test
    void observedProjectSettingsFreezeExactRuntimeFacts() throws Exception {
        UUID project = UUID.fromString(
            "cc090000-0000-0000-0000-000000000002"
        );
        var settings = new PushEvaluatorLlmSettingsResolver.ResolvedSettings(
            PushEvaluatorLlmSettingsResolver.VERSION,
            project,
            "TOV_POSITIONING_CLAIM",
            PushEvaluatorLlmSettingsResolver.Source.PROJECT_DEFAULT,
            9,
            0,
            new PushEvaluatorLlmSettingsPort.Values(
                PushLlmProvider.OLLAMA,
                "custom:latest",
                new BigDecimal("0.27")
            ),
            "c".repeat(64)
        );
        var facts = new PushSemanticRuntimeCapabilityPort.RuntimeFacts(
            "0.18.3",
            "custom:latest",
            "sha256:" + "d".repeat(64),
            "custom-family",
            "14B",
            "Q4_K_M",
            65_536,
            Set.of("completion")
        );

        var manifest = PushSemanticResolvedInferenceManifest.resolve(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            new ModelConfiguration(BigDecimal.ZERO, 4096),
            settings,
            facts
        );

        assertThat(manifest.manifestVersion())
            .isEqualTo(PushSemanticResolvedInferenceManifest.OBSERVED_VERSION);
        assertThat(manifest.modelName()).isEqualTo("custom:latest");
        assertThat(manifest.options().temperature()).isEqualTo(0.27);
        assertThat(manifest.runtimeObservation().runtimeVersion())
            .isEqualTo("0.18.3");
        assertThat(manifest.runtimeObservation().fingerprint())
            .matches("[0-9a-f]{64}");
        var mapper = new ObjectMapper();
        String json = mapper.writeValueAsString(manifest);
        assertThat(json).contains("runtimeObservation", "reportedManifestDigest");
        assertThat(mapper.readValue(
            json,
            PushSemanticResolvedInferenceManifest.Manifest.class
        )).isEqualTo(manifest);
        assertThatThrownBy(() -> PushSemanticResolvedInferenceManifest.resolve(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            new ModelConfiguration(BigDecimal.ZERO, 4096),
            settings,
            new PushSemanticRuntimeCapabilityPort.RuntimeFacts(
                "0.18.3",
                "different:latest",
                "sha256:" + "e".repeat(64),
                "custom-family",
                "14B",
                "Q4_K_M",
                65_536,
                Set.of("completion")
            )
        )).hasMessageContaining("incompatible");
    }

    @Test
    void projectSnapshotOverridesOnlyModelAndTemperatureAndChangesIdentity() {
        UUID project = UUID.fromString(
            "cc090000-0000-0000-0000-000000000001"
        );
        var values = new PushEvaluatorLlmSettingsPort.Values(
            PushLlmProvider.OLLAMA,
            "custom:latest",
            new BigDecimal("0.45")
        );
        var projectSettings = new PushEvaluatorLlmSettingsResolver.ResolvedSettings(
            PushEvaluatorLlmSettingsResolver.VERSION,
            project,
            "TOV_POSITIONING_CLAIM",
            PushEvaluatorLlmSettingsResolver.Source.PROJECT_DEFAULT,
            7,
            0,
            values,
            "a".repeat(64)
        );
        var evaluatorSettings = new PushEvaluatorLlmSettingsResolver.ResolvedSettings(
            PushEvaluatorLlmSettingsResolver.VERSION,
            project,
            "TOV_POSITIONING_CLAIM",
            PushEvaluatorLlmSettingsResolver.Source.EVALUATOR_OVERRIDE,
            7,
            3,
            values,
            "b".repeat(64)
        );
        ModelConfiguration version = new ModelConfiguration(
            BigDecimal.ZERO,
            4096
        );

        var projectManifest = PushSemanticResolvedInferenceManifest.resolve(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            version,
            projectSettings
        );
        var evaluatorManifest = PushSemanticResolvedInferenceManifest.resolve(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            version,
            evaluatorSettings
        );

        assertThat(projectManifest.modelName()).isEqualTo("custom:latest");
        assertThat(projectManifest.options().temperature()).isEqualTo(0.45);
        assertThat(projectManifest.maxOutputTokens()).isEqualTo(4096);
        assertThat(projectManifest.modelSource()).isEqualTo("PROJECT_DEFAULT");
        assertThat(projectManifest.projectDefaultModelRevision())
            .isEqualTo("project:7;evaluator:0");
        assertThat(projectManifest.projectDefaultModelRevisionStatus())
            .isEqualTo(PushEvaluatorLlmSettingsResolver.VERSION);
        assertThat(evaluatorManifest.modelSource())
            .isEqualTo("EVALUATOR_OVERRIDE");
        assertThat(evaluatorManifest.manifestDigest())
            .isNotEqualTo(projectManifest.manifestDigest());
        assertThatThrownBy(() -> PushSemanticResolvedInferenceManifest.resolve(
            SemanticTaskType.FINDING_VERIFY,
            version,
            projectSettings
        )).hasMessageContaining("configurable evaluators");
    }
}
