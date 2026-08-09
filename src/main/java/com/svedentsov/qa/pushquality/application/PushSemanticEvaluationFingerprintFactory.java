package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .FingerprintComponent;
import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .FullEvaluationFingerprint;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .RemediationTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;

import static com.svedentsov.qa.pushquality.application
        .PushSemanticOllamaCapabilityProbe.CHAT_TEMPLATE_DIGEST;
import static com.svedentsov.qa.pushquality.application
        .PushSemanticOllamaCapabilityProbe.MANIFEST_DIGEST;
import static com.svedentsov.qa.pushquality.application
        .PushSemanticOllamaCapabilityProbe.MODEL_CONFIG_DIGEST;
import static com.svedentsov.qa.pushquality.application
        .PushSemanticOllamaCapabilityProbe.MODEL_NAME;
import static com.svedentsov.qa.pushquality.application
        .PushSemanticOllamaCapabilityProbe.MODEL_WEIGHTS_DIGEST;
import static com.svedentsov.qa.pushquality.application
        .PushSemanticOllamaCapabilityProbe.PARAMETERS_DIGEST;
import static com.svedentsov.qa.pushquality.application
        .PushSemanticOllamaCapabilityProbe.RUNTIME_CONTAINER_IMAGE_DIGEST;
import static com.svedentsov.qa.pushquality.application
        .PushSemanticOllamaCapabilityProbe.RUNTIME_VERSION;
import static com.svedentsov.qa.pushquality.application
        .PushSemanticPlanningBudget.MAX_CALLS_PER_ROW;
import static com.svedentsov.qa.pushquality.application
        .PushSemanticPlanningBudget.MAX_CALLS_PER_RUN;
import static com.svedentsov.qa.pushquality.application
        .PushSemanticPlanningBudget.MAX_REMEDIATION_CALLS_PER_ROW;
import static com.svedentsov.qa.pushquality.application
        .PushSemanticPlanningBudget.MAX_TOKENS_PER_ROW;
import static com.svedentsov.qa.pushquality.application
        .PushSemanticPlanningBudget.MAX_TOKENS_PER_RUN;
import static com.svedentsov.qa.pushquality.application
        .PushSemanticPlanningBudget.MAX_VERIFIER_CALLS_PER_ROW;
import static com.svedentsov.qa.pushquality.domain
        .PushRemediationContracts.REMEDIATION_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushSemanticDecisionContracts.REVIEW_ROUTING_POLICY_VERSION;

/**
 * Builds the one exhaustive production cache identity for a private task.
 *
 * <p>The provider/platform names are represented by bounded server codes;
 * their actual project-selected values are carried by the immutable platform
 * profile and full config digest. Model layer values are the digests from the
 * pinned Ollama manifest, not aliases reconstructed from the model tag.</p>
 */
@Component
public final class PushSemanticEvaluationFingerprintFactory {

    public static final String VERSION =
            "push-semantic-production-fingerprint-manifest-v1";
    private static final String TAXONOMY_VERSION =
            "push-semantic-output-taxonomy-v1";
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
            SemanticTaskInput input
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
        EnumMap<FingerprintComponent, String> values =
                new EnumMap<>(FingerprintComponent.class);

        put(values, FingerprintComponent.LOCALE, item.locale());
        put(values, FingerprintComponent.CAMPAIGN_TYPE,
                item.campaignType());
        put(values, FingerprintComponent.PLATFORM, "PUSH");
        put(values, FingerprintComponent.PROVIDER, "CONFIG_BOUND");
        put(values, FingerprintComponent.PLATFORM_PROFILE_VERSION,
                item.platformProfileVersion());
        put(values, FingerprintComponent.PROVIDER_PROFILE_VERSION,
                item.platformProfileVersion());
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
                versions.promptVersion());
        put(values, FingerprintComponent.PROMPT_DIGEST,
                versions.promptDigest());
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
        put(values, FingerprintComponent.MODEL_PROVIDER, "OLLAMA");
        put(values, FingerprintComponent.MODEL_VERSION, MODEL_NAME);
        put(values, FingerprintComponent.MODEL_CAPABILITY_PROFILE_VERSION,
                versions.modelCapabilityProfileVersion()
                        + "@"
                        + versions.modelFingerprint());
        put(values, FingerprintComponent.INFERENCE_RUNTIME, "OLLAMA");
        put(values, FingerprintComponent.RUNTIME_VERSION, RUNTIME_VERSION);
        put(values, FingerprintComponent.RUNTIME_CONTAINER_IMAGE_DIGEST,
                RUNTIME_CONTAINER_IMAGE_DIGEST);
        put(values, FingerprintComponent.RUNTIME_PARALLELISM, "1");
        put(values, FingerprintComponent.MODEL_MANIFEST_DIGEST,
                MANIFEST_DIGEST);
        put(values, FingerprintComponent.MODEL_WEIGHTS_DIGEST,
                MODEL_WEIGHTS_DIGEST);
        put(values, FingerprintComponent.MODEL_CONFIG_DIGEST,
                MODEL_CONFIG_DIGEST);
        put(values, FingerprintComponent.CHAT_TEMPLATE_DIGEST,
                CHAT_TEMPLATE_DIGEST);
        put(values, FingerprintComponent.PARAMETERS_DIGEST,
                PARAMETERS_DIGEST);
        put(values, FingerprintComponent.QUANTIZATION, "MXFP4");
        put(values, FingerprintComponent.CHAT_TEMPLATE_VERSION,
                "gpt-oss-ollama-template-v1");
        put(values, FingerprintComponent.REASONING_TEMPLATE_VERSION,
                "gpt-oss-reasoning-control-v1");
        put(values, FingerprintComponent.TEMPLATE_RENDERER_VERSION,
                "ollama-template-renderer-0.18.2");
        put(values, FingerprintComponent.STRUCTURED_OUTPUT_MODE,
                "JSON_SCHEMA");
        put(values, FingerprintComponent.SAMPLER_VERSION,
                "ollama-sampler-0.18.2");
        put(values, FingerprintComponent.SEED, "424242");
        put(values, FingerprintComponent.SEED_CONTROLLABLE, "true");
        put(values, FingerprintComponent.TEMPERATURE, "0");
        put(values, FingerprintComponent.TOP_P, "1");
        put(values, FingerprintComponent.TOP_K, "0");
        put(values, FingerprintComponent.MIN_P, "0");
        put(values, FingerprintComponent.REPEAT_PENALTY, "1");
        put(values, FingerprintComponent.CONTEXT_WINDOW,
                Integer.toString(PushSemanticTaskRuntimePolicy
                        .contextTokens(requiredInput.taskType())));
        put(values, FingerprintComponent.MAX_OUTPUT_TOKENS,
                Integer.toString(PushSemanticTaskRuntimePolicy
                        .outputTokens(requiredInput.taskType())));
        put(values, FingerprintComponent.REASONING_EFFORT,
                requiredInput.taskType() == SemanticTaskType.FINDING_VERIFY
                        ? "MEDIUM"
                        : "LOW");
        put(values, FingerprintComponent.TOOLS_ENABLED, "false");
        put(values, FingerprintComponent.STREAM_ENABLED, "false");
        put(values, FingerprintComponent.TIMEOUT_MILLIS,
                Integer.toString(PushSemanticTaskRuntimePolicy
                        .PROVIDER_TIMEOUT_MILLIS));
        put(values, FingerprintComponent.MAX_ITEMS_PER_CALL,
                Integer.toString(maxItems(requiredInput.taskType())));
        put(values, FingerprintComponent.MAX_CANDIDATES_PER_ITEM,
                Integer.toString(maxCandidates(requiredInput.taskType())));
        put(values, FingerprintComponent.MAX_VERIFIER_CALLS_PER_ITEM,
                Integer.toString(MAX_VERIFIER_CALLS_PER_ROW));
        put(values, FingerprintComponent.MAX_REMEDIATION_CALLS_PER_ITEM,
                Integer.toString(MAX_REMEDIATION_CALLS_PER_ROW));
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
        put(values, FingerprintComponent.REDUCER_VERSION,
                PushSemanticResultReducer.VERSION);
        put(values, FingerprintComponent.RETRY_POLICY_VERSION,
                PushSemanticRetryPolicy.VERSION);
        put(values, FingerprintComponent.CIRCUIT_BREAKER_POLICY_VERSION,
                "push-semantic-circuit-breaker-v1");
        put(values, FingerprintComponent.FALLBACK_POLICY_VERSION,
                "push-semantic-no-fallback-v1");
        put(values, FingerprintComponent.FAIL_CLOSED_POLICY_VERSION,
                REVIEW_ROUTING_POLICY_VERSION);
        put(values, FingerprintComponent.REMEDIATION_POLICY_VERSION,
                versions.recommendationPolicyVersion());
        put(values, FingerprintComponent.REMEDIATION_TEMPLATE_VERSION,
                REMEDIATION_VERSION);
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
            case RemediationTaskInput value -> value.item();
        };
    }

    private static String campaignContext(SemanticContentItem item) {
        StringBuilder canonical = new StringBuilder(VERSION)
                .append('|').append(item.locale())
                .append('|').append(item.campaignType())
                .append('|').append(item.platformProfileVersion());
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
            case FINDING_VERIFY, REMEDIATION_PLAN -> 1;
        };
    }

    private static int maxCandidates(SemanticTaskType taskType) {
        return switch (taskType) {
            case CLAIM_EXTRACT, LANGUAGE_RELATION_EVALUATE -> 5;
            case TONE_SAFETY_CLASSIFY -> 3;
            case CONFIGURABLE_EVALUATOR_EXECUTE -> 1;
            case FINDING_VERIFY, REMEDIATION_PLAN -> 1;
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
}
