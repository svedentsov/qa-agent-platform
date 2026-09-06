package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.svedentsov.qa.pushquality.application.PushSemanticLlmRequestSecurityGuard.SecuredRequest;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Inspects the raw pinned Ollama response before generic clients, logging or
 * persistence can erase provider side-channel evidence. Only one final
 * assistant content channel can become an opaque guarded output.
 */
@Component
public final class PushSemanticProviderResponseGuard {

    private static final int MAX_PROVIDER_ENVELOPE_BYTES = 262_144;
    private static final int MAX_FINAL_OUTPUT_BYTES = 131_072;
    private static final Set<String> TOOL_CHANNEL_FIELDS = Set.of(
        "toolcalls",
        "toolcall",
        "tools",
        "functioncall",
        "functioncalls",
        "function",
        "functions"
    );
    private static final Set<String> REASONING_CHANNEL_FIELDS = Set.of(
        "thinking",
        "reasoning",
        "analysis"
    );
    private static final Set<String> PARALLEL_FINAL_FIELDS = Set.of(
        "response",
        "output",
        "outputtext",
        "choices"
    );
    private static final Set<String> ALLOWED_ROOT_FIELDS = Set.of(
        "model",
        "created_at",
        "message",
        "done",
        "done_reason",
        "total_duration",
        "load_duration",
        "prompt_eval_count",
        "prompt_eval_duration",
        "eval_count",
        "eval_duration",
        "thinking",
        "reasoning",
        "analysis"
    );
    private static final Set<String> ALLOWED_MESSAGE_FIELDS = Set.of(
        "role",
        "content",
        "thinking",
        "reasoning",
        "analysis"
    );
    private static final Set<String> NUMERIC_TELEMETRY_FIELDS = Set.of(
        "total_duration",
        "load_duration",
        "prompt_eval_count",
        "prompt_eval_duration",
        "eval_count",
        "eval_duration"
    );
    private static final ObjectMapper STRICT_JSON =
        JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(
                DeserializationFeature
                    .FAIL_ON_TRAILING_TOKENS
            )
            .build();

    /**
     * Captures only complete, strictly parsed token counters. Security and
     * output guards intentionally run later so a truncated or otherwise
     * rejected response cannot erase already trustworthy usage evidence.
     */
    public ProviderUsageTelemetry captureUsage(
        String rawProviderEnvelope
    ) {
        try {
            JsonNode root = parse(rawProviderEnvelope);
            if (!root.isObject()) {
                return ProviderUsageTelemetry.unavailable();
            }
            JsonNode input = root.get("prompt_eval_count");
            JsonNode output = root.get("eval_count");
            if (!validTokenCounter(input)
                || !validTokenCounter(output)) {
                return ProviderUsageTelemetry.unavailable();
            }
            JsonNode inputDuration = root.get("prompt_eval_duration");
            JsonNode outputDuration = root.get("eval_duration");
            boolean timingsConfirmed = validDurationCounter(inputDuration)
                && validDurationCounter(outputDuration);
            JsonNode totalDuration = root.get("total_duration");
            JsonNode loadDuration = root.get("load_duration");
            boolean lifecycleTimingsConfirmed = timingsConfirmed
                && validDurationCounter(totalDuration)
                && validNonNegativeDurationCounter(loadDuration)
                && totalDuration.asLong()
                >= loadDuration.asLong()
                + inputDuration.asLong()
                + outputDuration.asLong();
            return ProviderUsageTelemetry.confirmed(
                (int) input.asLong(),
                (int) output.asLong(),
                timingsConfirmed ? inputDuration.asLong() : 0L,
                timingsConfirmed ? outputDuration.asLong() : 0L,
                timingsConfirmed,
                lifecycleTimingsConfirmed ? totalDuration.asLong() : 0L,
                lifecycleTimingsConfirmed ? loadDuration.asLong() : 0L,
                lifecycleTimingsConfirmed
            );
        } catch (ProviderResponseRejectedException ignored) {
            return ProviderUsageTelemetry.unavailable();
        }
    }

    /** Restore only a previously inspected final channel, never a fabricated provider envelope. */
    public GuardedStructuredOutput restorePersisted(
        SecuredRequest request, String output, PushSemanticGuardedResponseReceipt receipt
    ) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(receipt, "guarded response receipt");
        if (output == null || output.isBlank()
            || output.getBytes(StandardCharsets.UTF_8).length > MAX_FINAL_OUTPUT_BYTES
            || receipt.taskType() != request.taskType()
            || !receipt.securedRequestDigest().equals(request.securedRequestDigest())
            || !receipt.providerOutputDigest().equals(digest(output))) {
            throw new IllegalArgumentException("Persisted guarded response binding is invalid");
        }
        return new GuardedStructuredOutput(receipt.taskType(), receipt.securedRequestDigest(),
            output, receipt.providerOutputDigest(), receipt.providerReasoningDiscarded(),
            receipt.inputTokens(), receipt.outputTokens(), receipt.totalDurationNanos());
    }

    private static boolean validTokenCounter(JsonNode value) {
        return value != null
            && value.isIntegralNumber()
            && value.canConvertToLong()
            && value.asLong() >= 0
            && value.asLong() <= Integer.MAX_VALUE;
    }

    private static boolean validDurationCounter(JsonNode value) {
        return value != null
            && value.isIntegralNumber()
            && value.canConvertToLong()
            && value.asLong() > 0;
    }

    private static boolean validNonNegativeDurationCounter(JsonNode value) {
        return value != null
            && value.isIntegralNumber()
            && value.canConvertToLong()
            && value.asLong() >= 0;
    }

    public GuardedStructuredOutput inspectPinnedOllama(
        SecuredRequest securedRequest,
        String rawProviderEnvelope
    ) {
        if (securedRequest == null) {
            throw rejected(
                ResponseViolation.REQUEST_CAPABILITY_MISSING
            );
        }
        JsonNode root = parse(rawProviderEnvelope);
        if (!root.isObject()) {
            throw rejected(
                ResponseViolation.PROVIDER_ENVELOPE_INVALID
            );
        }
        if (root.has("error")) {
            throw rejected(ResponseViolation.PROVIDER_ERROR_PRESENT);
        }
        if (containsField(root, TOOL_CHANNEL_FIELDS)) {
            throw rejected(ResponseViolation.TOOL_CHANNEL_PRESENT);
        }
        boolean reasoningDiscarded = containsField(
            root,
            REASONING_CHANNEL_FIELDS
        );
        if (containsRootField(root, PARALLEL_FINAL_FIELDS)) {
            throw rejected(
                ResponseViolation.NON_FINAL_CHANNEL_PRESENT
            );
        }
        requireAllowedFields(root, ALLOWED_ROOT_FIELDS);
        JsonNode model = root.get("model");
        if (model == null
            || !model.isTextual()
            || !securedRequest.requestOptions()
            .modelName()
            .equals(model.asText())) {
            throw rejected(ResponseViolation.MODEL_MISMATCH);
        }
        validateTelemetry(root);
        if (!root.path("done").isBoolean()
            || !root.path("done").asBoolean()) {
            throw rejected(
                ResponseViolation.CONTINUATION_PRESENT
            );
        }
        JsonNode doneReason = root.get("done_reason");
        if (doneReason != null
            && doneReason.isTextual()
            && "length".equals(doneReason.asText())) {
            throw rejected(
                ResponseViolation.GENERATION_LIMIT_REACHED
            );
        }
        if (doneReason != null
            && (!doneReason.isTextual()
            || !"stop".equals(doneReason.asText()))) {
            throw rejected(
                ResponseViolation.DONE_REASON_INVALID
            );
        }
        JsonNode message = root.path("message");
        if (!message.isObject()
            || !"assistant".equals(message.path("role").asText())) {
            throw rejected(
                ResponseViolation.FINAL_MESSAGE_INVALID
            );
        }
        requireAllowedFields(message, ALLOWED_MESSAGE_FIELDS);
        JsonNode content = message.get("content");
        if (content == null || !content.isTextual()) {
            throw rejected(
                ResponseViolation.FINAL_CONTENT_INVALID
            );
        }
        String output = content.asText();
        if (output.isBlank()) {
            throw rejected(
                reasoningDiscarded
                    ? ResponseViolation
                      .FINAL_CONTENT_EMPTY_AFTER_REASONING
                    : ResponseViolation.FINAL_CONTENT_EMPTY
            );
        }
        if (output.getBytes(StandardCharsets.UTF_8).length
            > MAX_FINAL_OUTPUT_BYTES) {
            throw rejected(
                ResponseViolation.FINAL_CONTENT_TOO_LARGE
            );
        }
        return new GuardedStructuredOutput(
            securedRequest.taskType(),
            securedRequest.securedRequestDigest(),
            output,
            digest(output),
            reasoningDiscarded,
            telemetryInt(root, "prompt_eval_count"),
            telemetryInt(root, "eval_count"),
            telemetryLong(root, "total_duration")
        );
    }

    private static int telemetryInt(JsonNode root, String field) {
        JsonNode value = root.get(field);
        if (value == null) {
            return 0;
        }
        long parsed = value.asLong();
        if (parsed > Integer.MAX_VALUE) {
            throw rejected(
                ResponseViolation.PROVIDER_ENVELOPE_INVALID
            );
        }
        return (int) parsed;
    }

    private static long telemetryLong(JsonNode root, String field) {
        JsonNode value = root.get(field);
        return value == null ? 0L : value.asLong();
    }

    private static JsonNode parse(String rawProviderEnvelope) {
        if (rawProviderEnvelope == null
            || rawProviderEnvelope.isBlank()
            || rawProviderEnvelope
            .getBytes(StandardCharsets.UTF_8).length
            > MAX_PROVIDER_ENVELOPE_BYTES) {
            throw rejected(
                ResponseViolation.PROVIDER_ENVELOPE_INVALID
            );
        }
        try {
            return STRICT_JSON.readTree(rawProviderEnvelope);
        } catch (JsonProcessingException exception) {
            throw rejected(
                ResponseViolation.PROVIDER_ENVELOPE_INVALID
            );
        }
    }

    private static boolean containsRootField(
        JsonNode root,
        Set<String> forbidden
    ) {
        var fields = root.fieldNames();
        while (fields.hasNext()) {
            if (forbidden.contains(normalize(fields.next()))) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsField(
        JsonNode node,
        Set<String> forbidden
    ) {
        if (node.isObject()) {
            for (var field : node.properties()) {
                if (forbidden.contains(normalize(field.getKey()))
                    || containsField(field.getValue(), forbidden)) {
                    return true;
                }
            }
            return false;
        }
        if (node.isArray()) {
            for (JsonNode child : node) {
                if (containsField(child, forbidden)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void requireAllowedFields(
        JsonNode object,
        Set<String> allowed
    ) {
        var fields = object.fieldNames();
        while (fields.hasNext()) {
            if (!allowed.contains(fields.next())) {
                throw rejected(
                    ResponseViolation.PROVIDER_ENVELOPE_INVALID
                );
            }
        }
    }

    private static void validateTelemetry(JsonNode root) {
        JsonNode createdAt = root.get("created_at");
        if (createdAt != null && !createdAt.isTextual()) {
            throw rejected(
                ResponseViolation.PROVIDER_ENVELOPE_INVALID
            );
        }
        for (String field : NUMERIC_TELEMETRY_FIELDS) {
            JsonNode value = root.get(field);
            if (value != null
                && (!value.isIntegralNumber()
                || !value.canConvertToLong()
                || value.asLong() < 0)) {
                throw rejected(
                    ResponseViolation.PROVIDER_ENVELOPE_INVALID
                );
            }
        }
    }

    private static String normalize(String value) {
        return value.replace("-", "")
            .replace("_", "")
            .toLowerCase(Locale.ROOT);
    }

    private static ProviderResponseRejectedException rejected(
        ResponseViolation violation
    ) {
        return new ProviderResponseRejectedException(violation);
    }

    private static String digest(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            digest.update(ByteBuffer.allocate(Integer.BYTES)
                .putInt(bytes.length)
                .array());
            digest.update(bytes);
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception exception) {
            throw new IllegalStateException(
                "Could not fingerprint semantic provider output",
                exception
            );
        }
    }

    public enum ResponseViolation {
        REQUEST_CAPABILITY_MISSING,
        PROVIDER_ENVELOPE_INVALID,
        PROVIDER_ERROR_PRESENT,
        MODEL_MISMATCH,
        TOOL_CHANNEL_PRESENT,
        CONTINUATION_PRESENT,
        NON_FINAL_CHANNEL_PRESENT,
        GENERATION_LIMIT_REACHED,
        DONE_REASON_INVALID,
        FINAL_MESSAGE_INVALID,
        FINAL_CONTENT_INVALID,
        FINAL_CONTENT_EMPTY,
        FINAL_CONTENT_EMPTY_AFTER_REASONING,
        FINAL_CONTENT_TOO_LARGE
    }

    public static final class ProviderResponseRejectedException
        extends IllegalArgumentException {

        private final ResponseViolation violation;

        private ProviderResponseRejectedException(
            ResponseViolation violation
        ) {
            super(
                "semantic provider response rejected: "
                    + violation.name()
            );
            this.violation = Objects.requireNonNull(
                violation,
                "violation"
            );
        }

        public ResponseViolation violation() {
            return violation;
        }
    }

    public static final class GuardedStructuredOutput {

        private final SemanticTaskType taskType;
        private final String securedRequestDigest;
        private final String structuredOutput;
        private final String outputDigest;
        private final boolean providerReasoningDiscarded;
        private final int inputTokens;
        private final int outputTokens;
        private final long totalDurationNanos;

        private GuardedStructuredOutput(
            SemanticTaskType taskType,
            String securedRequestDigest,
            String structuredOutput,
            String outputDigest,
            boolean providerReasoningDiscarded,
            int inputTokens,
            int outputTokens,
            long totalDurationNanos
        ) {
            this.taskType = Objects.requireNonNull(
                taskType,
                "taskType"
            );
            this.securedRequestDigest = Objects.requireNonNull(
                securedRequestDigest,
                "securedRequestDigest"
            );
            this.structuredOutput = Objects.requireNonNull(
                structuredOutput,
                "structuredOutput"
            );
            this.outputDigest = Objects.requireNonNull(
                outputDigest,
                "outputDigest"
            );
            this.providerReasoningDiscarded =
                providerReasoningDiscarded;
            this.inputTokens = inputTokens;
            this.outputTokens = outputTokens;
            this.totalDurationNanos = totalDurationNanos;
        }

        public SemanticTaskType taskType() {
            return taskType;
        }

        public String securedRequestDigest() {
            return securedRequestDigest;
        }

        public String structuredOutput() {
            return structuredOutput;
        }

        public String outputDigest() {
            return outputDigest;
        }

        public boolean providerReasoningDiscarded() {
            return providerReasoningDiscarded;
        }

        public int inputTokens() {
            return inputTokens;
        }

        public int outputTokens() {
            return outputTokens;
        }

        public long totalDurationNanos() {
            return totalDurationNanos;
        }

        @Override
        public String toString() {
            return "GuardedStructuredOutput[taskType="
                + taskType
                + ", securedRequestDigest="
                + securedRequestDigest
                + ", outputDigest="
                + outputDigest
                + ", providerReasoningDiscarded="
                + providerReasoningDiscarded
                + ", inputTokens=" + inputTokens
                + ", outputTokens=" + outputTokens
                + ", totalDurationNanos=" + totalDurationNanos
                + "]";
        }
    }

    public record ProviderUsageTelemetry(
        int inputTokens,
        int outputTokens,
        long inputProcessingNanos,
        long outputProcessingNanos,
        boolean confirmed,
        boolean timingsConfirmed,
        long providerTotalDurationNanos,
        long providerLoadDurationNanos,
        boolean lifecycleTimingsConfirmed
    ) {

        public ProviderUsageTelemetry {
            if (inputTokens < 0
                || outputTokens < 0
                || inputProcessingNanos < 0
                || outputProcessingNanos < 0
                || providerTotalDurationNanos < 0
                || providerLoadDurationNanos < 0
                || (!confirmed
                && (inputTokens != 0 || outputTokens != 0))
                || (!timingsConfirmed
                && (inputProcessingNanos != 0
                    || outputProcessingNanos != 0))
                || (timingsConfirmed && !confirmed)
                || (timingsConfirmed
                && (inputProcessingNanos == 0
                    || outputProcessingNanos == 0))
                || (!lifecycleTimingsConfirmed
                && (providerTotalDurationNanos != 0
                    || providerLoadDurationNanos != 0))
                || (lifecycleTimingsConfirmed && !timingsConfirmed)
                || (lifecycleTimingsConfirmed
                && (providerTotalDurationNanos == 0
                    || providerTotalDurationNanos
                    < providerLoadDurationNanos
                    + inputProcessingNanos
                    + outputProcessingNanos))) {
                throw new IllegalArgumentException(
                    "semantic provider usage telemetry is invalid"
                );
            }
        }

        public static ProviderUsageTelemetry confirmed(
            int inputTokens,
            int outputTokens
        ) {
            return new ProviderUsageTelemetry(
                inputTokens,
                outputTokens,
                0,
                0,
                true,
                false,
                0,
                0,
                false
            );
        }

        public static ProviderUsageTelemetry confirmed(
            int inputTokens,
            int outputTokens,
            long inputProcessingNanos,
            long outputProcessingNanos,
            boolean timingsConfirmed
        ) {
            return new ProviderUsageTelemetry(
                inputTokens,
                outputTokens,
                inputProcessingNanos,
                outputProcessingNanos,
                true,
                timingsConfirmed,
                0,
                0,
                false
            );
        }

        public static ProviderUsageTelemetry confirmed(
            int inputTokens,
            int outputTokens,
            long inputProcessingNanos,
            long outputProcessingNanos,
            boolean timingsConfirmed,
            long providerTotalDurationNanos,
            long providerLoadDurationNanos,
            boolean lifecycleTimingsConfirmed
        ) {
            return new ProviderUsageTelemetry(
                inputTokens,
                outputTokens,
                inputProcessingNanos,
                outputProcessingNanos,
                true,
                timingsConfirmed,
                providerTotalDurationNanos,
                providerLoadDurationNanos,
                lifecycleTimingsConfirmed
            );
        }

        public static ProviderUsageTelemetry unavailable() {
            return new ProviderUsageTelemetry(
                0,
                0,
                0,
                0,
                false,
                false,
                0,
                0,
                false
            );
        }
    }
}
