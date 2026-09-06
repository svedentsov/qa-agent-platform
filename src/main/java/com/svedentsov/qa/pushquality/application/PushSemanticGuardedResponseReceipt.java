package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderResponseGuard.GuardedStructuredOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;

/** Exact, source-free guard metadata. Missing historical receipts remain unknown. */
public record PushSemanticGuardedResponseReceipt(
    String receiptVersion, SemanticTaskType taskType, String securedRequestDigest,
    String providerOutputDigest, Boolean providerReasoningDiscarded,
    Integer inputTokens, Integer outputTokens, Long totalDurationNanos, String digest
) {
    public static final String VERSION = "push-semantic-guarded-response-receipt-v1";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public PushSemanticGuardedResponseReceipt {
        if (!VERSION.equals(receiptVersion)) throw new IllegalArgumentException("Unsupported guarded response receipt");
        Objects.requireNonNull(taskType, "taskType");
        Objects.requireNonNull(providerReasoningDiscarded, "providerReasoningDiscarded");
        if (inputTokens == null || outputTokens == null || totalDurationNanos == null
            || inputTokens < 0 || outputTokens < 0 || totalDurationNanos < 0) {
            throw new IllegalArgumentException("Invalid guarded response telemetry");
        }
        for (String hash : new String[]{securedRequestDigest, providerOutputDigest, digest}) {
            if (hash == null || !hash.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Invalid guarded response digest");
        }
        if (!digest.equals(calculate(taskType, securedRequestDigest, providerOutputDigest,
            providerReasoningDiscarded, inputTokens, outputTokens, totalDurationNanos))) {
            throw new IllegalArgumentException("Guarded response receipt digest mismatch");
        }
    }

    /** Only the opaque response guard supplies new execution evidence. */
    public static PushSemanticGuardedResponseReceipt capture(GuardedStructuredOutput guarded) {
        Objects.requireNonNull(guarded, "guarded");
        return new PushSemanticGuardedResponseReceipt(VERSION, guarded.taskType(), guarded.securedRequestDigest(),
            guarded.outputDigest(), guarded.providerReasoningDiscarded(), guarded.inputTokens(), guarded.outputTokens(),
            guarded.totalDurationNanos(), calculate(guarded.taskType(), guarded.securedRequestDigest(), guarded.outputDigest(),
                guarded.providerReasoningDiscarded(), guarded.inputTokens(), guarded.outputTokens(), guarded.totalDurationNanos()));
    }

    /** The provider guard hashes the UTF-8 byte length followed by those exact bytes. */
    public boolean matchesOutput(String responseText) {
        if (responseText == null) return false;
        try {
            byte[] bytes = responseText.getBytes(StandardCharsets.UTF_8);
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            hash.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
            hash.update(bytes);
            return providerOutputDigest.equals(HexFormat.of().formatHex(hash.digest()));
        } catch (NoSuchAlgorithmException error) { throw new IllegalStateException("SHA-256 unavailable", error); }
    }

    private static String calculate(SemanticTaskType taskType, String request, String output,
        boolean discarded, int inputTokens, int outputTokens, long duration) {
        return PushEvaluatorConfigurationFingerprint.digest(MAPPER, Map.of(
            "receiptVersion", VERSION, "taskType", taskType.name(), "securedRequestDigest", request,
            "providerOutputDigest", output, "providerReasoningDiscarded", discarded,
            "inputTokens", inputTokens, "outputTokens", outputTokens, "totalDurationNanos", duration));
    }
}
