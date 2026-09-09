package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushLlmProvider;
import com.svedentsov.qa.pushquality.domain.PushOllamaRuntimeOptions;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Set;

/**
 * Prompt-free, server-owned facts shared by dispatch, security and cache identity.
 */
public final class PushSemanticResolvedInferenceManifest {

    public static final String VERSION = "push-semantic-resolved-inference-v1";
    public static final String OBSERVED_VERSION =
        "push-semantic-resolved-inference-v2";
    public static final String RUNTIME_OBSERVATION_VERSION =
        "ollama-runtime-observation-v1";

    private PushSemanticResolvedInferenceManifest() {
    }

    public static Manifest resolve(SemanticTaskType taskType, ModelConfiguration configuration) {
        SemanticTaskType task = Objects.requireNonNull(taskType, "taskType");
        return new Manifest(
            VERSION, PushSemanticTaskRuntimePolicy.VERSION, task, PushLlmProvider.OLLAMA,
            PushSemanticTaskRuntimePolicy.PINNED_MODEL, "PINNED_RUNTIME_POLICY",
            null, "NOT_USED_BY_PINNED_RUNTIME",
            PushSemanticTaskRuntimePolicy.outputTokens(task, configuration),
            PushSemanticTaskRuntimePolicy.runtimeOptions(task, configuration),
            PushSemanticTaskRuntimePolicy.PROVIDER_TIMEOUT_MILLIS,
            "JSON_SCHEMA", false, false, null, null
        );
    }

    /**
     * Resolves one already-authorized project/evaluator settings snapshot.
     * This method is pure: callers must persist the returned manifest before
     * dispatch and retries must reuse that persisted value.
     */
    public static Manifest resolve(
        SemanticTaskType taskType,
        ModelConfiguration configuration,
        PushEvaluatorLlmSettingsResolver.ResolvedSettings settings
    ) {
        SemanticTaskType task = Objects.requireNonNull(taskType, "taskType");
        if (task != SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE) {
            throw new IllegalArgumentException(
                "Project evaluator LLM settings apply only to configurable evaluators"
            );
        }
        ModelConfiguration modelConfiguration = Objects.requireNonNull(
            configuration,
            "configuration"
        );
        var resolved = Objects.requireNonNull(settings, "settings");
        ModelConfiguration effective = new ModelConfiguration(
            resolved.values().temperature(),
            modelConfiguration.maxOutputTokens()
        );
        return new Manifest(
            VERSION,
            PushSemanticTaskRuntimePolicy.VERSION,
            task,
            resolved.values().provider(),
            resolved.values().modelName(),
            resolved.source().name(),
            resolved.revisionCoordinate(),
            PushEvaluatorLlmSettingsResolver.VERSION,
            PushSemanticTaskRuntimePolicy.outputTokens(task, effective),
            PushSemanticTaskRuntimePolicy.runtimeOptions(task, effective),
            PushSemanticTaskRuntimePolicy.PROVIDER_TIMEOUT_MILLIS,
            "JSON_SCHEMA",
            false,
            false,
            null,
            null
        );
    }

    /**
     * Resolves settings together with the exact prompt-free runtime facts seen
     * before admission. The observation is immutable and travels with the
     * batch, so retries never re-resolve today's project defaults.
     */
    public static Manifest resolve(
        SemanticTaskType taskType,
        ModelConfiguration configuration,
        PushEvaluatorLlmSettingsResolver.ResolvedSettings settings,
        PushSemanticRuntimeCapabilityPort.RuntimeFacts runtimeFacts
    ) {
        Manifest configured = resolve(taskType, configuration, settings);
        return observe(configured, runtimeFacts);
    }

    /**
     * Adds prompt-free facts without re-resolving or changing any admitted dispatch option.
     */
    public static Manifest observe(Manifest configured,
                                   PushSemanticRuntimeCapabilityPort.RuntimeFacts runtimeFacts) {
        Objects.requireNonNull(configured, "configured");
        if (configured.runtimeObservation() != null) {
            throw new IllegalArgumentException("Inference already has a frozen runtime observation");
        }
        RuntimeObservation observation = RuntimeObservation.capture(runtimeFacts);
        if (!configured.modelName().equals(observation.modelName())
            || observation.nativeContextTokens()
            < configured.options().numContextTokens()
            || !observation.capabilities().contains("completion")) {
            throw new IllegalArgumentException(
                "Resolved model is incompatible with configurable evaluator runtime"
            );
        }
        return new Manifest(
            OBSERVED_VERSION,
            configured.runtimePolicyVersion(),
            configured.taskType(),
            configured.provider(),
            configured.modelName(),
            configured.modelSource(),
            configured.projectDefaultModelRevision(),
            configured.projectDefaultModelRevisionStatus(),
            configured.maxOutputTokens(),
            configured.options(),
            configured.providerTimeoutPolicyMillis(),
            configured.structuredOutputMode(),
            configured.toolsEnabled(),
            configured.streamEnabled(),
            observation,
            null
        );
    }

    /**
     * No credentials, prompt or source data. Runtime facts are prompt-free.
     */
    public record Manifest(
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
        public Manifest {
            if (!VERSION.equals(manifestVersion)
                && !OBSERVED_VERSION.equals(manifestVersion)) {
                throw new IllegalArgumentException(
                    "Unsupported resolved inference manifest"
                );
            }
            Objects.requireNonNull(runtimePolicyVersion, "runtimePolicyVersion");
            Objects.requireNonNull(taskType, "taskType");
            Objects.requireNonNull(provider, "provider");
            Objects.requireNonNull(modelName, "modelName");
            Objects.requireNonNull(modelSource, "modelSource");
            Objects.requireNonNull(projectDefaultModelRevisionStatus, "projectDefaultModelRevisionStatus");
            Objects.requireNonNull(options, "options");
            Objects.requireNonNull(structuredOutputMode, "structuredOutputMode");
            if (maxOutputTokens <= 0 || providerTimeoutPolicyMillis <= 0) {
                throw new IllegalArgumentException("Resolved inference limits must be positive");
            }
            if (OBSERVED_VERSION.equals(manifestVersion)
                != (runtimeObservation != null)) {
                throw new IllegalArgumentException(
                    "Observed inference manifest requires exact runtime facts"
                );
            }
            if (runtimeObservation != null
                && (!modelName.equals(runtimeObservation.modelName())
                || runtimeObservation.nativeContextTokens()
                < options.numContextTokens())) {
                throw new IllegalArgumentException(
                    "Runtime observation does not cover resolved inference"
                );
            }
            // Length-delimited, named fields; never record.toString or mutable runtime state.
            String exact = runtimeObservation == null ? digest(
                "manifestVersion", manifestVersion, "runtimePolicyVersion", runtimePolicyVersion,
                "taskType", taskType.name(), "provider", provider.name(), "modelName", modelName,
                "modelSource", modelSource, "projectDefaultModelRevision", projectDefaultModelRevision,
                "projectDefaultModelRevisionStatus", projectDefaultModelRevisionStatus,
                "maxOutputTokens", Integer.toString(maxOutputTokens),
                "options", options.canonicalFingerprintInput(),
                "providerTimeoutPolicyMillis", Integer.toString(providerTimeoutPolicyMillis),
                "structuredOutputMode", structuredOutputMode,
                "toolsEnabled", Boolean.toString(toolsEnabled),
                "streamEnabled", Boolean.toString(streamEnabled)
            ) : digest(
                "manifestVersion", manifestVersion, "runtimePolicyVersion", runtimePolicyVersion,
                "taskType", taskType.name(), "provider", provider.name(), "modelName", modelName,
                "modelSource", modelSource, "projectDefaultModelRevision", projectDefaultModelRevision,
                "projectDefaultModelRevisionStatus", projectDefaultModelRevisionStatus,
                "maxOutputTokens", Integer.toString(maxOutputTokens),
                "options", options.canonicalFingerprintInput(),
                "providerTimeoutPolicyMillis", Integer.toString(providerTimeoutPolicyMillis),
                "structuredOutputMode", structuredOutputMode,
                "toolsEnabled", Boolean.toString(toolsEnabled),
                "streamEnabled", Boolean.toString(streamEnabled),
                "runtimeObservationFingerprint", runtimeObservation == null
                                                 ? null : runtimeObservation.fingerprint()
            );
            if (manifestDigest != null && !manifestDigest.equals(exact)) {
                throw new IllegalArgumentException("Resolved inference manifest digest mismatch");
            }
            manifestDigest = exact;
        }
    }

    /**
     * Exact facts returned by the local runtime; no prompt or source data.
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
        @com.fasterxml.jackson.databind.annotation.JsonDeserialize(as = java.util.LinkedHashSet.class)
        Set<String> capabilities,
        String fingerprint
    ) {
        public RuntimeObservation {
            if (!RUNTIME_OBSERVATION_VERSION.equals(observationVersion)) {
                throw new IllegalArgumentException(
                    "Unsupported runtime observation"
                );
            }
            runtimeVersion = required(runtimeVersion, "runtimeVersion");
            modelName = required(modelName, "modelName");
            reportedManifestDigest = required(
                reportedManifestDigest,
                "reportedManifestDigest"
            );
            modelFamily = required(modelFamily, "modelFamily");
            parameterSize = required(parameterSize, "parameterSize");
            quantization = required(quantization, "quantization");
            if (nativeContextTokens <= 0) {
                throw new IllegalArgumentException(
                    "Observed context size must be positive"
                );
            }
            // This array is part of an already persisted batch digest. Preserve
            // its exact wire order on reads: Set.copyOf randomizes iteration
            // between JVMs. New observations are sorted once by capture().
            capabilities = java.util.Collections.unmodifiableSet(new java.util.LinkedHashSet<>(
                Objects.requireNonNull(capabilities, "capabilities")));
            String[] canonicalCapabilities = capabilities.stream()
                .sorted(Comparator.naturalOrder())
                .toArray(String[]::new);
            String[] values = new String[18 + canonicalCapabilities.length];
            int index = 0;
            values[index++] = "observationVersion";
            values[index++] = observationVersion;
            values[index++] = "runtimeVersion";
            values[index++] = runtimeVersion;
            values[index++] = "modelName";
            values[index++] = modelName;
            values[index++] = "reportedManifestDigest";
            values[index++] = reportedManifestDigest;
            values[index++] = "modelFamily";
            values[index++] = modelFamily;
            values[index++] = "parameterSize";
            values[index++] = parameterSize;
            values[index++] = "quantization";
            values[index++] = quantization;
            values[index++] = "nativeContextTokens";
            values[index++] = Integer.toString(nativeContextTokens);
            values[index++] = "capabilities";
            values[index++] = Integer.toString(canonicalCapabilities.length);
            for (String capability : canonicalCapabilities) {
                values[index++] = capability;
            }
            String exact = digest(values);
            if (fingerprint != null && !fingerprint.equals(exact)) {
                throw new IllegalArgumentException(
                    "Runtime observation fingerprint mismatch"
                );
            }
            fingerprint = exact;
        }

        public static RuntimeObservation capture(
            PushSemanticRuntimeCapabilityPort.RuntimeFacts facts
        ) {
            var value = Objects.requireNonNull(facts, "runtimeFacts");
            return new RuntimeObservation(
                RUNTIME_OBSERVATION_VERSION,
                value.runtimeVersion(),
                value.modelName(),
                value.manifestDigest(),
                value.modelFamily(),
                value.parameterSize(),
                value.quantization(),
                value.nativeContextTokens(),
                new java.util.TreeSet<>(value.capabilities()),
                null
            );
        }

        private static String required(String value, String field) {
            if (value == null || value.isBlank() || value.trim().length() > 255) {
                throw new IllegalArgumentException(field + " is invalid");
            }
            return value.trim();
        }
    }

    private static String digest(String... values) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String value : values) {
                byte[] bytes = value == null ? null : value.getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(Integer.BYTES)
                    .putInt(bytes == null ? -1 : bytes.length).array());
                if (bytes != null) {
                    digest.update(bytes);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }
}
