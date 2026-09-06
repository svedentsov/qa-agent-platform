package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts.FingerprintComponent;
import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts.FullEvaluationFingerprint;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.*;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;

import static com.svedentsov.qa.pushquality.application.PushSemanticOllamaCapabilityProbe.*;
import static com.svedentsov.qa.pushquality.application.PushSemanticPlanningBudget.*;
import static com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts.REVIEW_ROUTING_POLICY_VERSION;

/**
 * Builds the one exhaustive production cache identity for a private task.
 *
 * <p>Inference settings come from the exact stored call instruction and the
 * same pinned policy as dispatch. Capability fingerprint is a separately
 * captured observation; legacy pinned artifact constants below are policy
 * expectations, not newly observed runtime facts or project-default revisions.</p>
 */
@Component
public final class PushSemanticEvaluationFingerprintFactory {

    public static final String VERSION = "push-semantic-production-fingerprint-manifest-v3";
    private static final String TAXONOMY_VERSION = "push-semantic-output-taxonomy-v1";
    private final PushSemanticTaskContractRegistry taskContracts;

    @Autowired
    public PushSemanticEvaluationFingerprintFactory(
        PushSemanticTaskContractRegistry taskContracts
    ) {
        this.taskContracts = Objects.requireNonNull(
            taskContracts,
            "taskContracts"
        );
    }

    public FullEvaluationFingerprint create(
        PushSemanticBatchAccess access,
        SemanticTaskInput input,
        PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction instruction
    ) {
        PushSemanticBatchAccess requiredAccess = Objects.requireNonNull(
            access,
            "access"
        );
        SemanticTaskInput requiredInput = Objects.requireNonNull(
            input,
            "input"
        );
        if (requiredInput.taskType() != requiredAccess.taskType()) {
            throw new IllegalArgumentException(
                "semantic cache task binding is invalid"
            );
        }
        String taskInputFingerprint =
            PushSemanticTaskInputFingerprint.digest(requiredInput);
        if (!taskInputFingerprint.equals(
            requiredAccess.taskInputFingerprint()
        )) {
            throw new IllegalArgumentException(
                "semantic cache input binding is invalid"
            );
        }
        SemanticContentItem item = item(requiredInput);
        PushSemanticBatchVersions versions = requiredAccess.versions();
        var requiredInstruction = Objects.requireNonNull(instruction, "instruction");
        validateInstruction(requiredAccess, requiredInput, requiredInstruction);
        var inference = versions.resolvedInferenceManifest();
        if (inference == null) {
            throw new IllegalArgumentException(
                "semantic cache inference manifest is missing"
            );
        }
        if (inference.taskType() != requiredInput.taskType()) {
            throw new IllegalArgumentException(
                "semantic cache inference binding is invalid"
            );
        }
        var observation = inference.runtimeObservation();
        var options = inference.options();
        EnumMap<FingerprintComponent, String> values =
            new EnumMap<>(FingerprintComponent.class);

        put(values, FingerprintComponent.CAMPAIGN_CONTEXT_FINGERPRINT,
            campaignContext(item));
        put(values, FingerprintComponent.TASK_INPUT_FINGERPRINT,
            taskInputFingerprint);
        put(values, FingerprintComponent.CONFIG_FINGERPRINT,
            requiredAccess.configFingerprint());
        put(values, FingerprintComponent.EVALUATION_PROFILE_VERSION,
            versions.evaluationProfileVersion());
        put(values, FingerprintComponent.DETERMINISTIC_RULE_SET_VERSION,
            PushDeterministicRuleEngine.RULE_SET_VERSION);
        put(values, FingerprintComponent.PROMPT_VERSION,
            requiredInstruction.versionBinding());
        put(values, FingerprintComponent.PROMPT_DIGEST,
            requiredInstruction.promptDigest());
        put(values, FingerprintComponent.RUBRIC_VERSION,
            versions.rubricVersion());
        put(values, FingerprintComponent.RUBRIC_DIGEST,
            versions.rubricDigest());
        put(values, FingerprintComponent.OUTPUT_SCHEMA_VERSION,
            versions.outputSchemaVersion());
        put(values, FingerprintComponent.OUTPUT_SCHEMA_DIGEST,
            requiredInput.taskType()
                == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
                ? taskContracts.responseSchema(requiredInput)
                .schemaDigest()
                : versions.outputSchemaDigest());
        put(values, FingerprintComponent.TAXONOMY_VERSION,
            TAXONOMY_VERSION);
        put(values, FingerprintComponent.TAXONOMY_DIGEST,
            digest(TAXONOMY_VERSION));
        put(values, FingerprintComponent.INFERENCE_MANIFEST_VERSION, inference.manifestVersion());
        put(values, FingerprintComponent.INFERENCE_MANIFEST_DIGEST, inference.manifestDigest());
        put(values, FingerprintComponent.RUNTIME_POLICY_VERSION, inference.runtimePolicyVersion());
        put(values, FingerprintComponent.MODEL_PROVIDER, inference.provider().name());
        put(values, FingerprintComponent.MODEL_VERSION, inference.modelName());
        put(values, FingerprintComponent.MODEL_CAPABILITY_PROFILE_VERSION,
            versions.modelCapabilityProfileVersion()
                + "@"
                + versions.modelFingerprint());
        put(values, FingerprintComponent.INFERENCE_RUNTIME, inference.provider().name());
        put(values, FingerprintComponent.RUNTIME_VERSION,
            observation == null ? RUNTIME_VERSION
                : observedVersion("ollama-runtime", observation));
        put(values, FingerprintComponent.RUNTIME_CONTAINER_IMAGE_DIGEST,
            observation == null ? RUNTIME_CONTAINER_IMAGE_DIGEST
                : unobservedDigest("runtime-container-image", observation));
        put(values, FingerprintComponent.RUNTIME_PARALLELISM, "1");
        put(values, FingerprintComponent.MODEL_MANIFEST_DIGEST,
            observation == null ? MANIFEST_DIGEST
                : reportedDigest(observation));
        put(values, FingerprintComponent.MODEL_WEIGHTS_DIGEST,
            observation == null ? MODEL_WEIGHTS_DIGEST
                : unobservedDigest("model-weights", observation));
        put(values, FingerprintComponent.MODEL_CONFIG_DIGEST,
            observation == null ? MODEL_CONFIG_DIGEST
                : unobservedDigest("model-config", observation));
        put(values, FingerprintComponent.CHAT_TEMPLATE_DIGEST,
            observation == null ? CHAT_TEMPLATE_DIGEST
                : unobservedDigest("chat-template", observation));
        put(values, FingerprintComponent.PARAMETERS_DIGEST,
            observation == null ? PARAMETERS_DIGEST
                : unobservedDigest("model-parameters", observation));
        put(values, FingerprintComponent.QUANTIZATION,
            observation == null ? "MXFP4" : observedCode(observation));
        put(values, FingerprintComponent.CHAT_TEMPLATE_VERSION,
            observation == null ? "gpt-oss-ollama-template-v1"
                : observedVersion("ollama-template-unobserved", observation));
        put(values, FingerprintComponent.REASONING_TEMPLATE_VERSION,
            observation == null ? "gpt-oss-reasoning-control-v1"
                : observedVersion("reasoning-template-unobserved", observation));
        put(values, FingerprintComponent.TEMPLATE_RENDERER_VERSION,
            observation == null ? "ollama-template-renderer-0.18.2"
                : observedVersion("ollama-renderer", observation));
        put(values, FingerprintComponent.STRUCTURED_OUTPUT_MODE,
            inference.structuredOutputMode());
        put(values, FingerprintComponent.SAMPLER_VERSION,
            observation == null ? "ollama-sampler-0.18.2"
                : observedVersion("ollama-sampler", observation));
        put(values, FingerprintComponent.SEED, Integer.toString(options.seed()));
        put(values, FingerprintComponent.SEED_CONTROLLABLE,
            Boolean.toString(observation == null));
        put(values, FingerprintComponent.TEMPERATURE, Double.toString(options.temperature()));
        put(values, FingerprintComponent.TOP_P, Double.toString(options.topP()));
        put(values, FingerprintComponent.TOP_K, Integer.toString(options.topK()));
        put(values, FingerprintComponent.MIN_P, Double.toString(options.minP()));
        put(values, FingerprintComponent.REPEAT_PENALTY, Double.toString(options.repeatPenalty()));
        put(values, FingerprintComponent.CONTEXT_WINDOW,
            Integer.toString(options.numContextTokens()));
        put(values, FingerprintComponent.MAX_OUTPUT_TOKENS,
            Integer.toString(inference.maxOutputTokens()));
        put(values, FingerprintComponent.REASONING_EFFORT,
            options.reasoningLevel().name());
        put(values, FingerprintComponent.TOOLS_ENABLED, Boolean.toString(inference.toolsEnabled()));
        put(values, FingerprintComponent.STREAM_ENABLED, Boolean.toString(inference.streamEnabled()));
        put(values, FingerprintComponent.TIMEOUT_POLICY_MILLIS,
            Integer.toString(inference.providerTimeoutPolicyMillis()));
        put(values, FingerprintComponent.MAX_ITEMS_PER_CALL,
            Integer.toString(maxItems(requiredInput.taskType())));
        put(values, FingerprintComponent.MAX_CANDIDATES_PER_ITEM,
            Integer.toString(maxCandidates(requiredInput.taskType())));
        put(values, FingerprintComponent.MAX_VERIFIER_CALLS_PER_ITEM,
            Integer.toString(MAX_VERIFIER_CALLS_PER_ROW));
        put(values, FingerprintComponent.MAX_ATTEMPTS,
            Integer.toString(PushSemanticRetryPolicy.MAX_ATTEMPTS));
        put(values, FingerprintComponent.ROW_CALL_BUDGET,
            Integer.toString(MAX_CALLS_PER_ROW));
        put(values, FingerprintComponent.RUN_CALL_BUDGET,
            Integer.toString(MAX_CALLS_PER_RUN));
        put(values, FingerprintComponent.ROW_TOKEN_BUDGET,
            Integer.toString(MAX_TOKENS_PER_ROW));
        put(values, FingerprintComponent.RUN_TOKEN_BUDGET,
            Integer.toString(MAX_TOKENS_PER_RUN));
        put(values, FingerprintComponent.RUN_WALL_TIME_MILLIS,
            Long.toString(PushSemanticPlanningBudget.MAX_WALL_TIME
                .toMillis()));
        put(values, FingerprintComponent.RUN_BUDGET_POLICY_VERSION,
            PushSemanticPlanningBudget.RUN_BUDGET_POLICY_VERSION);
        put(values, FingerprintComponent.QUEUE_CONCURRENCY,
            Integer.toString(
                PushSemanticExecutionQueue.MAX_CONCURRENCY
            ));
        put(values, FingerprintComponent.QUEUE_HIGH_WATERMARK,
            Integer.toString(
                PushSemanticExecutionQueue.HIGH_WATERMARK
            ));
        put(values, FingerprintComponent.QUEUE_LOW_WATERMARK,
            Integer.toString(
                PushSemanticExecutionQueue.LOW_WATERMARK
            ));
        put(values, FingerprintComponent.BACKPRESSURE_POLICY_VERSION,
            "push-semantic-backpressure-v1");
        put(values, FingerprintComponent.STAGE_PLANNER_VERSION,
            PushSemanticStagePlanner.VERSION);
        put(values, FingerprintComponent.SCHEMA_VALIDATOR_VERSION,
            ValidatedSemanticStageResultWrite
                .CONTRACT_VALIDATION_VERSION);
        put(values, FingerprintComponent.OUTPUT_VALIDATOR_VERSION,
            PushSemanticOutputValidator.fingerprintVersion(
                requiredInput.taskType()
            ));
        put(values, FingerprintComponent.EVIDENCE_VALIDATOR_VERSION,
            PushEvidenceGroundingValidator.VERSION);
        put(values, FingerprintComponent.REFERENCE_VALIDATOR_VERSION,
            ValidatedSemanticStageResultWrite
                .CONTRACT_VALIDATION_VERSION);
        put(values, FingerprintComponent.TAXONOMY_VALIDATOR_VERSION,
            PushSemanticOutputValidator.VERSION);
        put(values, FingerprintComponent.RETRY_POLICY_VERSION,
            PushSemanticRetryPolicy.VERSION);
        put(values, FingerprintComponent.CIRCUIT_BREAKER_POLICY_VERSION,
            "push-semantic-circuit-breaker-v1");
        put(values, FingerprintComponent.FALLBACK_POLICY_VERSION,
            "push-semantic-no-fallback-v1");
        put(values, FingerprintComponent.FAIL_CLOSED_POLICY_VERSION,
            REVIEW_ROUTING_POLICY_VERSION);
        put(values, FingerprintComponent.SANITIZER_VERSION,
            versions.sanitizerVersion());
        put(values, FingerprintComponent.REFERENCE_SNAPSHOT_VERSION,
            versions.referenceSnapshotVersion());

        return new FullEvaluationFingerprint(
            requiredAccess.projectId(),
            item.contentHash(),
            requiredInput.taskType(),
            Map.copyOf(values)
        );
    }

    private static void validateInstruction(
        PushSemanticBatchAccess access, SemanticTaskInput input,
        PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction instruction
    ) {
        if (instruction.taskType() != input.taskType()) {
            throw new IllegalArgumentException("semantic cache instruction task binding is invalid");
        }
        if (input instanceof ConfigurableEvaluatorTaskInput evaluator) {
            // The batch can pin a publication-wide digest; the immutable input pins
            // this exact call resolved upstream against that scoped publication.
            String exact = instruction.versionBinding().replaceFirst(
                "^global-evaluator-version:", "evaluator-version:");
            if (!evaluator.evaluatorVersion().equals(exact)) {
                throw new IllegalArgumentException("semantic cache evaluator instruction binding is invalid");
            }
        } else if (!access.versions().promptVersion().equals(instruction.versionBinding())
            || !access.versions().promptDigest().equals(instruction.promptDigest())) {
            throw new IllegalArgumentException("semantic cache instruction lineage is invalid");
        }
    }

    private static SemanticContentItem item(SemanticTaskInput input) {
        return switch (input) {
            case ContentTaskInput value -> {
                if (value.items().size() != 1) {
                    throw new IllegalArgumentException(
                        "row cache requires one content item"
                    );
                }
                yield value.items().getFirst();
            }
            case ConfigurableEvaluatorTaskInput value -> {
                SemanticContentItem first = value.items()
                    .getFirst()
                    .content();
                if (value.items().stream().anyMatch(ruleItem ->
                    !ruleItem.content().equals(first)
                        || !ruleItem.contentHash().equals(
                        first.contentHash()))) {
                    throw new IllegalArgumentException(
                        "row cache requires one immutable content item"
                    );
                }
                yield first;
            }
            case FindingVerifyTaskInput value -> value.item();
        };
    }

    private static String campaignContext(SemanticContentItem item) {
        StringBuilder canonical = new StringBuilder(VERSION);
        if (item.campaignContext() != null) {
            canonical.append('|').append(item.campaignContext());
        }
        item.deterministicSignals().stream()
            .sorted()
            .forEach(value -> canonical.append('|').append(value));
        item.referenceEvidence().stream()
            .sorted(java.util.Comparator.comparing(
                com.svedentsov.qa.pushquality.domain
                    .PushSemanticPromptContracts
                    .ReferenceEvidence::evidenceRef
            ))
            .forEach(evidence -> canonical
                .append('|').append(evidence.evidenceRef())
                .append('|').append(evidence.snapshotHash())
                .append('|').append(evidence.kind().name())
                .append('|').append(evidence.subjectRef())
                .append('|').append(evidence.factCode())
                .append('|').append(evidence.factValue()));
        return digest(canonical.toString());
    }

    private static int maxItems(SemanticTaskType taskType) {
        return switch (taskType) {
            case CLAIM_EXTRACT,
                 LANGUAGE_RELATION_EVALUATE,
                 TONE_SAFETY_CLASSIFY,
                 CONFIGURABLE_EVALUATOR_EXECUTE -> 8;
            case FINDING_VERIFY -> 1;
        };
    }

    private static int maxCandidates(SemanticTaskType taskType) {
        return switch (taskType) {
            case CLAIM_EXTRACT, LANGUAGE_RELATION_EVALUATE -> 5;
            case TONE_SAFETY_CLASSIFY -> 3;
            case CONFIGURABLE_EVALUATOR_EXECUTE -> 1;
            case FINDING_VERIFY -> 1;
        };
    }

    private static void put(
        Map<FingerprintComponent, String> values,
        FingerprintComponent component,
        String value
    ) {
        if (values.put(component, value) != null) {
            throw new IllegalStateException(
                "duplicate semantic fingerprint component "
                    + component
            );
        }
    }

    private static String digest(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = Objects.requireNonNull(value, "value")
                .getBytes(StandardCharsets.UTF_8);
            digest.update(ByteBuffer.allocate(Integer.BYTES)
                .putInt(bytes.length)
                .array());
            digest.update(bytes);
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception exception) {
            throw new IllegalStateException(
                "SHA-256 is unavailable",
                exception
            );
        }
    }

    private static String observedVersion(
        String prefix,
        PushSemanticResolvedInferenceManifest.RuntimeObservation observation
    ) {
        return prefix + "-" + observation.fingerprint().substring(0, 16);
    }

    private static String observedCode(
        PushSemanticResolvedInferenceManifest.RuntimeObservation observation
    ) {
        String value = observation.quantization();
        return value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,79}")
            ? value
            : "OBSERVED_" + observation.fingerprint().substring(0, 16);
    }

    private static String reportedDigest(
        PushSemanticResolvedInferenceManifest.RuntimeObservation observation
    ) {
        String value = observation.reportedManifestDigest()
            .toLowerCase(java.util.Locale.ROOT);
        if (value.startsWith("sha256:")) {
            value = value.substring("sha256:".length());
        }
        return value.matches("[0-9a-f]{64}")
            ? value
            : digest("reported-model-manifest:"
                + observation.reportedManifestDigest());
    }

    /** Hash sentinel for a fact the Ollama inspection API does not expose. */
    private static String unobservedDigest(
        String field,
        PushSemanticResolvedInferenceManifest.RuntimeObservation observation
    ) {
        return digest("UNOBSERVED_BY_OLLAMA_API:"
            + field + ":" + observation.fingerprint());
    }
}
