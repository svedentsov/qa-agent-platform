package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.ReferenceDependency;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.ReferenceState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.TransportConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Server-frozen, source-free dependencies, never an authorization or approval receipt. */
public record PushEvaluatorTestDependencies(
    String snapshotVersion,
    UUID projectId,
    UUID evaluatorVersionId,
    String materialFingerprint,
    ExecutionMechanism mechanism,
    PushSemanticResolvedInferenceManifest.Manifest inference,
    TransportConfiguration transport,
    Capability capability,
    List<ReferenceDependency> references,
    Map<String, String> runtimeContracts,
    String fingerprint
) {
    public static final String VERSION = "push-evaluator-test-dependencies-v1";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public PushEvaluatorTestDependencies {
        if (!VERSION.equals(snapshotVersion)) throw new IllegalArgumentException("Unsupported test dependencies");
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
        requireHash(materialFingerprint);
        Objects.requireNonNull(mechanism, "mechanism");
        boolean llm = mechanism == ExecutionMechanism.LLM;
        if (llm != (inference != null) || llm != (transport != null) || llm != (capability != null)) {
            throw new IllegalArgumentException("Only LLM execution has resolved model dependencies");
        }
        if (transport != null && (transport.configurationVersion() == null || transport.configurationVersion().isBlank()
            || transport.responseTimeoutMillis() <= 0 || transport.connectTimeoutMillis() <= 0 || transport.maxResponseBytes() <= 0)) {
            throw new IllegalArgumentException("Resolved transport limits are required");
        }
        references = List.copyOf(Objects.requireNonNull(references, "references")).stream()
            .sorted(Comparator.comparing(value -> value.type().name())).toList();
        if (references.stream().map(ReferenceDependency::type).distinct().count() != references.size()) {
            throw new IllegalArgumentException("A reference type must have one exact version");
        }
        for (var reference : references) {
            Objects.requireNonNull(reference.versionId(), "referenceVersionId");
            requireHash(reference.contentDigest());
            if (reference.state() != ReferenceState.AVAILABLE || !"AVAILABLE".equals(reference.reasonCode())
                || reference.sourceEntryCount() == null || reference.sourceEntryCount() < 0
                || reference.selectedEntryCount() == null || reference.selectedEntryCount() < 0
                || reference.selectedEntryCount() > reference.sourceEntryCount()
                || !reference.selectedEntryIds().isEmpty() && reference.selectedEntryCount() != reference.selectedEntryIds().size()
                || reference.selectedEntryIds().stream().anyMatch(Objects::isNull)
                || reference.selectedEntryIds().stream().distinct().count() != reference.selectedEntryIds().size()) {
                throw new IllegalArgumentException("Exact available reference dependencies are required");
            }
        }
        runtimeContracts = Map.copyOf(Objects.requireNonNull(runtimeContracts, "runtimeContracts"));
        if (runtimeContracts.isEmpty() || runtimeContracts.entrySet().stream().anyMatch(entry ->
            !entry.getKey().matches("[a-zA-Z][a-zA-Z0-9]{0,79}") || entry.getValue().isBlank() || entry.getValue().length() > 255)) {
            throw new IllegalArgumentException("Versioned runtime contracts are required");
        }
        var fields = new LinkedHashMap<String, Object>();
        fields.put("snapshotVersion", snapshotVersion);
        fields.put("projectId", projectId);
        fields.put("evaluatorVersionId", evaluatorVersionId);
        fields.put("materialFingerprint", materialFingerprint);
        fields.put("mechanism", mechanism);
        fields.put("inference", inference);
        fields.put("transport", transport);
        fields.put("capability", capability);
        fields.put("references", references);
        fields.put("runtimeContracts", runtimeContracts);
        String exact = PushEvaluatorConfigurationFingerprint.digest(MAPPER, fields);
        if (fingerprint != null && !fingerprint.equals(exact)) {
            throw new IllegalArgumentException("Test dependency fingerprint mismatch");
        }
        fingerprint = exact;
    }

    public void requireMaterial(PushEvaluatorExecutionMaterial material) {
        if (material == null || material.bindings().size() != 1 || !projectId.equals(material.projectId())
            || !evaluatorVersionId.equals(material.bindings().getFirst().evaluatorVersionId())
            || mechanism != material.bindings().getFirst().executionConfiguration().mechanism()
            || !materialFingerprint.equals(materialFingerprint(material))) {
            throw new IllegalArgumentException("Test dependencies belong to another execution material");
        }
        var requested = material.bindings().getFirst().executionConfiguration().inputs().stream()
            .filter(input -> input.source() == InputSource.PROJECT_REFERENCE).toList();
        if (requested.size() != references.size() || requested.stream().anyMatch(input -> references.stream().noneMatch(ref ->
            ref.type() == input.referenceType() && ref.versionId().equals(input.referenceVersionId())
                && ref.selectedEntryIds().equals(input.referenceEntryIds())))) {
            throw new IllegalArgumentException("Test reference dependencies do not match the saved mapping");
        }
        if (inference != null && inference.taskType() != material.bindings().getFirst().taskType()) {
            throw new IllegalArgumentException("Test inference belongs to another task");
        }
    }

    public static String materialFingerprint(PushEvaluatorExecutionMaterial material) {
        return PushEvaluatorConfigurationFingerprint.digest(MAPPER, Map.of("material", Objects.requireNonNull(material)));
    }

    /** Same canonical identity on saved expected material and retained execution input. */
    public static String runtimeConfigurationFingerprint(
        com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration configuration) {
        return PushEvaluatorConfigurationFingerprint.digest(MAPPER, Map.of(
            "version", "push-evaluator-runtime-configuration-fingerprint-v1",
            "configuration", Objects.requireNonNull(configuration)));
    }

    public PushSemanticLlmSettingsPort.Match compareRuntimeConfiguration(
        com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration actual) {
        String expected = runtimeContracts.get("runtimeConfigurationDigest");
        if (expected == null || actual == null) return PushSemanticLlmSettingsPort.Match.UNKNOWN;
        return expected.equals(runtimeConfigurationFingerprint(actual))
            ? PushSemanticLlmSettingsPort.Match.MATCH : PushSemanticLlmSettingsPort.Match.MISMATCH;
    }

    public record Capability(String profileVersion, String runtimeFingerprint) {
        public Capability {
            if (profileVersion == null || profileVersion.isBlank() || profileVersion.length() > 255) {
                throw new IllegalArgumentException("An exact capability profile is required");
            }
            requireHash(runtimeFingerprint);
        }
    }

    private static void requireHash(String value) {
        if (value == null || !value.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("A SHA-256 digest is required");
    }
}
