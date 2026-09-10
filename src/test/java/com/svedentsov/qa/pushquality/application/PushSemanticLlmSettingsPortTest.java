package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.TransportConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushSemanticLlmSettingsPort.Match.*;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticLlmSettingsPortTest {
    private final UUID project = UUID.randomUUID();
    private final PushSemanticResolvedInferenceManifest.Manifest inference =
        PushSemanticResolvedInferenceManifest.resolve(CONFIGURABLE_EVALUATOR_EXECUTE, ModelConfiguration.DEFAULT);
    private final PushSemanticTransportSnapshot transport = new PushSemanticTransportSnapshot(
        PushSemanticTransportSnapshot.VERSION, "transport-v1", 1_000_000_000L, 1000, 262144, null);
    private final PushEvaluatorTestDependencies expected = new PushEvaluatorTestDependencies(
        PushEvaluatorTestDependencies.VERSION, project, UUID.randomUUID(), "a".repeat(64), ExecutionMechanism.LLM,
        inference, new TransportConfiguration("transport-v1", 1000, 1000, 262144),
        new PushEvaluatorTestDependencies.Capability("cap-v1", "b".repeat(64)), List.of(), Map.of("test", "v1"), null);

    private PushSemanticLlmSettingsPort.Settings settings(PushSemanticResolvedInferenceManifest.Manifest actual,
                                                          PushSemanticTransportSnapshot actualTransport) {
        return new PushSemanticLlmSettingsPort.Settings(project, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            inference.taskType().name(), inference.modelName(), actual, actualTransport);
    }

    @Test
    void matchesExactRecordedSettings() {
        assertThat(settings(inference, transport).compare(expected)).isEqualTo(MATCH);
    }

    @Test
    void missingHistoricalSettingsRemainUnknown() {
        assertThat(settings(null, null).compare(expected)).isEqualTo(UNKNOWN);
        assertThat(settings(inference, null).compare(expected)).isEqualTo(UNKNOWN);
        assertThat(settings(null, transport).compare(expected)).isEqualTo(UNKNOWN);
    }

    @Test
    void historicalModelMismatchIsKnownEvenWithoutManifest() {
        var historical = new PushSemanticLlmSettingsPort.Settings(project, UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID(), inference.taskType().name(), "different-historical-model", null, null);
        assertThat(historical.compare(expected)).isEqualTo(MISMATCH);
    }

    @Test
    void historicalTaskMismatchIsKnownEvenWithoutManifest() {
        var historical = new PushSemanticLlmSettingsPort.Settings(project, UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID(), "DIFFERENT_HISTORICAL_TASK", inference.modelName(), null, transport);
        assertThat(historical.compare(expected)).isEqualTo(MISMATCH);
    }

    @Test
    void fractionalTimeoutIsNotRoundedIntoAMatch() {
        var changed = new PushSemanticTransportSnapshot(PushSemanticTransportSnapshot.VERSION,
            "transport-v1", 1_000_000_001L, 1000, 262144, null);
        assertThat(settings(inference, changed).compare(expected)).isEqualTo(MISMATCH);
        assertThat(settings(null, changed).compare(expected)).isEqualTo(MISMATCH);
    }

    @Test
    void changedModelOptionsAreNotCurrentDefaulted() {
        var changed = PushSemanticResolvedInferenceManifest.resolve(CONFIGURABLE_EVALUATOR_EXECUTE,
            new ModelConfiguration(new java.math.BigDecimal("0.3"), 1280));
        assertThat(settings(changed, transport).compare(expected)).isEqualTo(MISMATCH);
        assertThat(settings(changed, null).compare(expected)).isEqualTo(MISMATCH);
    }

    @Test
    void foreignProjectCannotBeCompared() {
        var foreign = new PushSemanticLlmSettingsPort.Settings(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID(), inference.taskType().name(), inference.modelName(), inference, transport);
        assertThatThrownBy(() -> foreign.compare(expected)).hasMessage("Settings project mismatch");
    }

    @Test
    void changedContextIsDetectedWithoutMutatingHistoricalSettings() {
        var options = inference.options();
        var oldOptions = new com.svedentsov.qa.pushquality.domain.PushOllamaRuntimeOptions(options.temperature(), options.seed(),
            24576, options.topP(), options.topK(), options.minP(), options.repeatPenalty(), options.reasoningLevel());
        var old = new PushSemanticResolvedInferenceManifest.Manifest(inference.manifestVersion(),
            "push-semantic-task-runtime-v7", inference.taskType(), inference.provider(), inference.modelName(),
            inference.modelSource(), inference.projectDefaultModelRevision(), inference.projectDefaultModelRevisionStatus(),
            inference.maxOutputTokens(), oldOptions, inference.providerTimeoutPolicyMillis(), inference.structuredOutputMode(),
            inference.toolsEnabled(), inference.streamEnabled(), null, null);
        var historical = settings(old, transport);
        assertThat(historical.compare(expected)).isEqualTo(MISMATCH);
        assertThat(historical.inference().options().numContextTokens()).isEqualTo(24576);
        assertThat(expected.inference().options().numContextTokens()).isEqualTo(32768);
    }

    @Test
    void mismatchedPhysicalIdentityIsRejected() {
        assertThatThrownBy(() -> new PushSemanticLlmSettingsPort.Settings(project, UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID(), inference.taskType().name(), "other-model", inference, transport))
            .hasMessage("Physical inference identity mismatch");
    }
}
