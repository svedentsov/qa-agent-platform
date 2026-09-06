package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Source-free configuration preview, never a historical receipt or approval.
 */
public final class PushEvaluatorExecutionContractContracts {
    public static final String VERSION = "push-evaluator-execution-contract-v1";
    public static final String FINGERPRINT_VERSION = "push-evaluator-configuration-dependencies-v1";

    private PushEvaluatorExecutionContractContracts() {
    }

    public enum ResolutionStatus {RESOLVED, PARTIAL}

    public enum ContractKind {CURRENT_DEPENDENCY_PREVIEW}

    public enum ContextSource {EVALUATOR_PUBLICATION, PROFILE_SNAPSHOT}

    public enum ObservationState {AVAILABLE, INCOMPATIBLE, UNAVAILABLE, NOT_USED}

    public enum ReferenceState {AVAILABLE, UNAVAILABLE}

    public record ExecutionContract(
        String contractVersion,
        ContractKind kind,
        ResolutionStatus status,
        UUID projectId,
        String evaluatorCode,
        UUID evaluatorVersionId,
        int evaluatorVersion,
        ExecutionContext context,
        SavedConfiguration saved,
        RuntimeConfiguration effectiveRuntimeConfiguration,
        InferenceConfiguration resolvedInference,
        TransportConfiguration currentTransport,
        ModelObservation modelObservation,
        List<ReferenceDependency> references,
        Map<String, String> runtimeContracts,
        String dependenciesFingerprintVersion,
        String dependenciesFingerprint,
        List<String> blockers,
        Instant observedAt,
        boolean providerCallMade,
        boolean readinessEvidenceCreated
    ) {
        public ExecutionContract {
            Objects.requireNonNull(context, "context");
            Objects.requireNonNull(saved, "saved");
            Objects.requireNonNull(modelObservation, "modelObservation");
            references = List.copyOf(references);
            runtimeContracts = Map.copyOf(runtimeContracts);
            blockers = List.copyOf(blockers);
            if (providerCallMade || readinessEvidenceCreated
                || status == ResolutionStatus.RESOLVED && (!blockers.isEmpty()
                || dependenciesFingerprint == null || !dependenciesFingerprint.matches("[a-f0-9]{64}"))
                || status == ResolutionStatus.PARTIAL && (blockers.isEmpty() || dependenciesFingerprint != null)) {
                throw new IllegalArgumentException("Execution preview cannot claim unsupported evidence");
            }
        }
    }

    public record ExecutionContext(
        ContextSource source,
        UUID profileId,
        UUID profileFamilyId,
        long profileVersion,
        String profileFingerprint,
        UUID publicationId,
        UUID snapshotId,
        String publicationVersion,
        String executionPlanDigest,
        String frozenBindingDigest,
        String unavailableReason
    ) {
    }

    public record SavedConfiguration(
        String contentDigest,
        String promptDigest,
        ModelBinding configuredModelBinding,
        ModelConfiguration modelConfiguration,
        RuntimeConfiguration runtimeConfiguration
    ) {
    }

    public record InferenceConfiguration(
        String manifestVersion,
        String runtimePolicyVersion,
        SemanticTaskType taskType,
        PushLlmProvider provider,
        String modelName,
        String modelSource,
        String projectDefaultModelRevision,
        String projectDefaultModelRevisionStatus,
        int maxOutputTokens,
        PushOllamaRuntimeOptions options,
        int providerTimeoutPolicyMillis,
        String structuredOutputMode,
        boolean toolsEnabled,
        boolean streamEnabled,
        RuntimeObservation runtimeObservation,
        String manifestDigest
    ) {
    }

    /**
     * Immutable prompt-free runtime facts frozen with an admitted manifest.
     */
    public record RuntimeObservation(
        String observationVersion,
        String runtimeVersion,
        String modelName,
        String reportedManifestDigest,
        String modelFamily,
        String parameterSize,
        String quantization,
        int nativeContextTokens,
        List<String> capabilities,
        String fingerprint
    ) {
        public RuntimeObservation {
            capabilities = List.copyOf(capabilities);
        }
    }

    /**
     * Values from the same live settings used by the HTTP adapter, not historical evidence.
     */
    public record TransportConfiguration(
        String configurationVersion,
        long responseTimeoutMillis,
        int connectTimeoutMillis,
        int maxResponseBytes
    ) {
    }

    /**
     * Observed now by a prompt-free capability probe; not the model of an old call.
     */
    public record ModelObservation(
        ObservationState state,
        String capabilityProfileVersion,
        String runtimeFingerprint,
        List<String> reasonCodes
    ) {
        public ModelObservation {
            reasonCodes = List.copyOf(reasonCodes);
        }
    }

    /**
     * Exact source-free dictionary identity, without entries, values or match results.
     */
    public record ReferenceDependency(
        ReferenceType type,
        UUID versionId,
        List<UUID> selectedEntryIds,
        ReferenceState state,
        String contentDigest,
        Integer sourceEntryCount,
        Integer selectedEntryCount,
        String reasonCode
    ) {
        public ReferenceDependency {
            selectedEntryIds = List.copyOf(selectedEntryIds);
        }
    }
}
