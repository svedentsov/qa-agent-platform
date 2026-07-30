package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticPromptEnvelopeFactory.PromptEnvelope;
import com.svedentsov.qa.pushquality.application
        .PushSemanticTaskContractRegistry.SemanticTaskContract;
import com.svedentsov.qa.pushquality.domain.PushSemanticJudgeSecurityContracts
        .JudgeSecurityPolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.shared.llm.JsonSchemaResponseFormat;
import com.svedentsov.qa.shared.llm.LlmProvider;
import com.svedentsov.qa.shared.llm.LlmRequestOptions;
import com.svedentsov.qa.shared.llm.OllamaRuntimeOptions;
import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Issues an ephemeral request capability only for the exact no-tools task
 * contract. The provider adapter added later must consume the secured snapshot,
 * rather than the caller's proposed options.
 */
@Component
public final class PushSemanticLlmRequestSecurityGuard {

    private static final LlmProvider PINNED_PROVIDER =
            LlmProvider.OLLAMA;
    private static final String PINNED_MODEL = "gpt-oss:20b";

    private final PushSemanticTaskContractRegistry taskContracts;
    private final PushSemanticPromptEnvelopeFactory promptEnvelopes;

    public PushSemanticLlmRequestSecurityGuard(
            PushSemanticTaskContractRegistry taskContracts,
            PushSemanticPromptEnvelopeFactory promptEnvelopes
    ) {
        this.taskContracts = Objects.requireNonNull(
                taskContracts,
                "taskContracts"
        );
        this.promptEnvelopes = Objects.requireNonNull(
                promptEnvelopes,
                "promptEnvelopes"
        );
    }

    public SecuredRequest validate(
            PromptEnvelope promptEnvelope,
            LlmRequestOptions proposed
    ) {
        if (!promptEnvelopes.isCanonical(promptEnvelope)) {
            throw rejected(RequestViolation.PROMPT_ENVELOPE_INVALID);
        }
        if (proposed == null) {
            throw rejected(RequestViolation.REQUEST_OPTIONS_MISSING);
        }
        SemanticTaskType taskType = promptEnvelope.taskType();
        SemanticTaskContract contract = taskContracts.require(taskType);
        if (proposed.provider() != PINNED_PROVIDER) {
            throw rejected(RequestViolation.PROVIDER_MISMATCH);
        }
        if (!PINNED_MODEL.equals(proposed.modelName())) {
            throw rejected(RequestViolation.MODEL_MISMATCH);
        }
        if (!Objects.equals(
                proposed.maxOutputTokens(),
                requiredOutputTokens(taskType)
        )) {
            throw rejected(
                    RequestViolation.OUTPUT_TOKEN_LIMIT_MISMATCH
            );
        }
        OllamaRuntimeOptions requiredRuntimeOptions =
                requiredRuntimeOptions(taskType);
        if (!requiredRuntimeOptions.equals(
                proposed.ollamaRuntimeOptions()
        )) {
            throw rejected(
                    RequestViolation.RUNTIME_OPTIONS_MISMATCH
            );
        }
        if (!proposed.json()) {
            throw rejected(RequestViolation.STRUCTURED_OUTPUT_REQUIRED);
        }
        if (proposed.applySystemPrompt()) {
            throw rejected(
                    RequestViolation.SYSTEM_PROMPT_OVERRIDE_ENABLED
            );
        }
        validateResponseFormat(contract, proposed.structuredOutputSchema());
        if (proposed.hasTools()) {
            throw rejected(RequestViolation.TOOLS_PRESENT);
        }
        if (proposed.toolChoice() != null) {
            throw rejected(RequestViolation.TOOL_CHOICE_PRESENT);
        }
        if (proposed.hasInputItems()) {
            throw rejected(RequestViolation.OUT_OF_BAND_INPUT_PRESENT);
        }
        if (proposed.hasPreviousResponseId()) {
            throw rejected(RequestViolation.CONTINUATION_PRESENT);
        }
        if (!Boolean.FALSE.equals(proposed.store())) {
            throw rejected(
                    RequestViolation.PROVIDER_STORAGE_NOT_DISABLED
            );
        }
        LlmRequestOptions securedOptions = new LlmRequestOptions(
                proposed.provider(),
                proposed.modelName(),
                true,
                false,
                proposed.maxOutputTokens(),
                contract.outputSchema().responseFormat(),
                List.of(),
                null,
                List.of(),
                null,
                false,
                requiredRuntimeOptions
        );
        return new SecuredRequest(
                promptEnvelope,
                securedOptions,
                securedRequestDigest(
                        promptEnvelope,
                        securedOptions,
                        contract
                )
        );
    }

    private static void validateResponseFormat(
            SemanticTaskContract contract,
            JsonSchemaResponseFormat proposed
    ) {
        if (proposed == null || !proposed.isUsable()) {
            throw rejected(RequestViolation.STRUCTURED_OUTPUT_REQUIRED);
        }
        if (!proposed.strict()) {
            throw rejected(RequestViolation.NON_STRICT_SCHEMA);
        }
        JsonSchemaResponseFormat required =
                contract.outputSchema().responseFormat();
        if (!required.name().equals(proposed.name())
                || !required.schema().equals(proposed.schema())) {
            throw rejected(RequestViolation.TASK_SCHEMA_MISMATCH);
        }
    }

    private static RequestRejectedException rejected(
            RequestViolation violation
    ) {
        return new RequestRejectedException(violation);
    }

    private static int requiredOutputTokens(
            SemanticTaskType taskType
    ) {
        return switch (taskType) {
            case CLAIM_EXTRACT -> 768;
            case LANGUAGE_RELATION_EVALUATE -> 2_048;
            case TONE_SAFETY_CLASSIFY, FINDING_VERIFY -> 1_024;
            case REMEDIATION_PLAN -> 512;
        };
    }

    private static OllamaRuntimeOptions requiredRuntimeOptions(
            SemanticTaskType taskType
    ) {
        OllamaRuntimeOptions.ReasoningLevel reasoning =
                OllamaRuntimeOptions.ReasoningLevel.LOW;
        return OllamaRuntimeOptions.deterministic(
                8192,
                424242,
                reasoning
        );
    }

    private static String securedRequestDigest(
            PromptEnvelope envelope,
            LlmRequestOptions options,
            SemanticTaskContract contract
    ) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            update(digest, envelope.envelopeDigest());
            update(digest, contract.securityPolicy().policyDigest());
            update(digest, options.provider().name());
            update(digest, options.modelName());
            update(
                    digest,
                    Integer.toString(options.maxOutputTokens())
            );
            update(
                    digest,
                    options.ollamaRuntimeOptions()
                            .canonicalFingerprintInput()
            );
            update(digest, contract.outputSchema().schemaDigest());
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Could not fingerprint secured semantic request",
                    exception
            );
        }
    }

    private static void update(
            MessageDigest digest,
            String value
    ) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES)
                .putInt(bytes.length)
                .array());
        digest.update(bytes);
    }

    public enum RequestViolation {
        PROMPT_ENVELOPE_INVALID,
        REQUEST_OPTIONS_MISSING,
        PROVIDER_MISMATCH,
        MODEL_MISMATCH,
        OUTPUT_TOKEN_LIMIT_MISMATCH,
        RUNTIME_OPTIONS_MISMATCH,
        STRUCTURED_OUTPUT_REQUIRED,
        NON_STRICT_SCHEMA,
        TASK_SCHEMA_MISMATCH,
        TOOLS_PRESENT,
        TOOL_CHOICE_PRESENT,
        OUT_OF_BAND_INPUT_PRESENT,
        CONTINUATION_PRESENT,
        PROVIDER_STORAGE_NOT_DISABLED,
        SYSTEM_PROMPT_OVERRIDE_ENABLED
    }

    public static final class RequestRejectedException
            extends IllegalArgumentException {

        private final RequestViolation violation;

        private RequestRejectedException(RequestViolation violation) {
            super("semantic LLM request rejected: " + violation.name());
            this.violation = Objects.requireNonNull(
                    violation,
                    "violation"
            );
        }

        public RequestViolation violation() {
            return violation;
        }
    }

    public static final class SecuredRequest {

        private final PromptEnvelope promptEnvelope;
        private final LlmRequestOptions requestOptions;
        private final String securedRequestDigest;

        private SecuredRequest(
                PromptEnvelope promptEnvelope,
                LlmRequestOptions requestOptions,
                String securedRequestDigest
        ) {
            this.promptEnvelope = Objects.requireNonNull(
                    promptEnvelope,
                    "promptEnvelope"
            );
            this.requestOptions = Objects.requireNonNull(
                    requestOptions,
                    "requestOptions"
            );
            this.securedRequestDigest = Objects.requireNonNull(
                    securedRequestDigest,
                    "securedRequestDigest"
            );
        }

        public SemanticTaskType taskType() {
            return promptEnvelope.taskType();
        }

        public SemanticTaskContract taskContract() {
            return promptEnvelope.taskContract();
        }

        public PromptEnvelope promptEnvelope() {
            return promptEnvelope;
        }

        public JudgeSecurityPolicy securityPolicy() {
            return taskContract().securityPolicy();
        }

        public LlmRequestOptions requestOptions() {
            return requestOptions;
        }

        public boolean internalToolExecutionEnabled() {
            return false;
        }

        public boolean rawProviderResponsePersistenceEnabled() {
            return false;
        }

        public boolean reasoningPersistenceEnabled() {
            return false;
        }

        public String securedRequestDigest() {
            return securedRequestDigest;
        }

        @Override
        public String toString() {
            return "SecuredRequest[taskType="
                    + taskType()
                    + ", policyVersion="
                    + securityPolicy().policyVersion()
                    + ", securedRequestDigest="
                    + securedRequestDigest
                    + ", schemaDigest="
                    + taskContract().outputSchema().schemaDigest()
                    + "]";
        }
    }
}
