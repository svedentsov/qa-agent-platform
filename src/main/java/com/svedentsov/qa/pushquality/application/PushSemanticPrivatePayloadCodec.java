package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .FindingVerifyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRelationOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationPlanOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneSafetyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ClaimVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .LanguageVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .RemediationTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ToneVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .VerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * Explicit codec for encrypted private payloads. The task discriminator is
 * server-owned; no polymorphic class name is accepted from stored JSON.
 */
@Component
public final class PushSemanticPrivatePayloadCodec {

    private static final String CODEC_VERSION =
            "push-semantic-private-payload-json-v1";

    private final ObjectMapper mapper;

    public PushSemanticPrivatePayloadCodec(ObjectMapper mapper) {
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    public byte[] encodeInput(SemanticTaskInput input) {
        Objects.requireNonNull(input, "input");
        ObjectNode envelope = mapper.createObjectNode();
        envelope.put("codecVersion", CODEC_VERSION);
        envelope.put("taskType", input.taskType().name());
        if (input instanceof FindingVerifyTaskInput verification) {
            envelope.put(
                    "candidateKind",
                    candidateKind(verification.candidate())
            );
        }
        envelope.set("payload", mapper.valueToTree(input));
        return write(envelope);
    }

    public SemanticTaskInput decodeInput(
            SemanticTaskType expectedTaskType,
            byte[] bytes
    ) {
        JsonNode envelope = readEnvelope(
                expectedTaskType,
                bytes,
                expectedTaskType == SemanticTaskType.FINDING_VERIFY
        );
        JsonNode payload = required(envelope, "payload");
        try {
            return switch (expectedTaskType) {
                case CLAIM_EXTRACT, LANGUAGE_RELATION_EVALUATE,
                        TONE_SAFETY_CLASSIFY ->
                        mapper.treeToValue(payload, ContentTaskInput.class);
                case CONFIGURABLE_EVALUATOR_EXECUTE ->
                        mapper.treeToValue(
                                payload,
                                ConfigurableEvaluatorTaskInput.class
                        );
                case REMEDIATION_PLAN ->
                        mapper.treeToValue(
                                payload,
                                RemediationTaskInput.class
                        );
                case FINDING_VERIFY ->
                        decodeVerification(envelope, payload);
            };
        } catch (Exception exception) {
            throw invalidPayload(exception);
        }
    }

    public byte[] encodeOutput(PushSemanticTaskOutput output) {
        Objects.requireNonNull(output, "output");
        ObjectNode envelope = mapper.createObjectNode();
        envelope.put("codecVersion", CODEC_VERSION);
        envelope.put("taskType", output.taskType().name());
        envelope.set("payload", mapper.valueToTree(output));
        return write(envelope);
    }

    public PushSemanticTaskOutput decodeOutput(
            SemanticTaskType expectedTaskType,
            byte[] bytes
    ) {
        JsonNode payload = required(
                readEnvelope(expectedTaskType, bytes, false),
                "payload"
        );
        try {
            return switch (expectedTaskType) {
                case CLAIM_EXTRACT ->
                        mapper.treeToValue(payload, ClaimExtractOutput.class);
                case LANGUAGE_RELATION_EVALUATE ->
                        mapper.treeToValue(
                                payload,
                                LanguageRelationOutput.class
                        );
                case TONE_SAFETY_CLASSIFY ->
                        mapper.treeToValue(payload, ToneSafetyOutput.class);
                case CONFIGURABLE_EVALUATOR_EXECUTE ->
                        mapper.treeToValue(payload, ConfigurableEvaluatorOutput.class);
                case FINDING_VERIFY ->
                        mapper.treeToValue(payload, FindingVerifyOutput.class);
                case REMEDIATION_PLAN ->
                        mapper.treeToValue(
                                payload,
                                RemediationPlanOutput.class
                        );
            };
        } catch (Exception exception) {
            throw invalidPayload(exception);
        }
    }

    private FindingVerifyTaskInput decodeVerification(
            JsonNode envelope,
            JsonNode payload
    ) throws Exception {
        SemanticContentItem item = mapper.treeToValue(
                required(payload, "item"),
                SemanticContentItem.class
        );
        JsonNode candidateNode = required(payload, "candidate");
        String candidateKind = text(envelope, "candidateKind");
        VerificationCandidate candidate = switch (candidateKind) {
            case "CLAIM" -> mapper.treeToValue(
                    candidateNode,
                    ClaimVerificationCandidate.class
            );
            case "LANGUAGE" -> mapper.treeToValue(
                    candidateNode,
                    LanguageVerificationCandidate.class
            );
            case "TONE" -> mapper.treeToValue(
                    candidateNode,
                    ToneVerificationCandidate.class
            );
            default -> throw new IllegalArgumentException(
                    "semantic verification candidate kind is invalid"
            );
        };
        return new FindingVerifyTaskInput(item, candidate);
    }

    private JsonNode readEnvelope(
            SemanticTaskType expectedTaskType,
            byte[] bytes,
            boolean candidateKindExpected
    ) {
        if (bytes == null
                || bytes.length < 1
                || bytes.length
                > PushSemanticPrivateArtifactPort.MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException(
                    "private semantic payload size is invalid"
            );
        }
        try {
            JsonNode root = mapper.readTree(bytes);
            if (!(root instanceof ObjectNode)
                    || root.size() != (candidateKindExpected ? 4 : 3)
                    || candidateKindExpected != root.has("candidateKind")
                    || !CODEC_VERSION.equals(
                    text(root, "codecVersion")
            )
                    || !expectedTaskType.name().equals(
                    text(root, "taskType")
            )) {
                throw new IllegalArgumentException(
                        "private semantic payload envelope is invalid"
                );
            }
            root.fieldNames().forEachRemaining(field -> {
                if (!field.equals("codecVersion")
                        && !field.equals("taskType")
                        && !field.equals("candidateKind")
                        && !field.equals("payload")) {
                    throw new IllegalArgumentException(
                            "private semantic payload field is invalid"
                    );
                }
            });
            return root;
        } catch (IllegalArgumentException exception) {
            throw exception;
        } catch (Exception exception) {
            throw invalidPayload(exception);
        }
    }

    private byte[] write(JsonNode value) {
        try {
            byte[] bytes = mapper.writeValueAsBytes(value);
            if (bytes.length < 1
                    || bytes.length
                    > PushSemanticPrivateArtifactPort.MAX_PAYLOAD_BYTES) {
                throw new IllegalArgumentException(
                        "private semantic payload exceeds the storage bound"
                );
            }
            return bytes;
        } catch (IllegalArgumentException exception) {
            throw exception;
        } catch (Exception exception) {
            throw invalidPayload(exception);
        }
    }

    private static JsonNode required(JsonNode object, String field) {
        JsonNode value = object.get(field);
        if (value == null || value.isNull()) {
            throw new IllegalArgumentException(
                    "private semantic payload is incomplete"
            );
        }
        return value;
    }

    private static String text(JsonNode object, String field) {
        JsonNode value = required(object, field);
        if (!value.isTextual()) {
            throw new IllegalArgumentException(
                    "private semantic payload discriminator is invalid"
            );
        }
        return value.textValue();
    }

    private static String candidateKind(
            VerificationCandidate candidate
    ) {
        return switch (candidate) {
            case ClaimVerificationCandidate ignored -> "CLAIM";
            case LanguageVerificationCandidate ignored -> "LANGUAGE";
            case ToneVerificationCandidate ignored -> "TONE";
        };
    }

    private static IllegalArgumentException invalidPayload(
            Exception exception
    ) {
        return new IllegalArgumentException(
                "private semantic payload is invalid",
                exception
        );
    }
}
