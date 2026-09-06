package com.svedentsov.qa.pushquality.evaluatorquality.application;

import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Vendor-neutral provenance envelope for one machine-executed Golden command.
 * The server derives the effective service principal and the canonical subject
 * hash; neither can be asserted by the caller.
 */
public record PushGoldenAiExecution(
    UUID receiptId,
    UUID principalGrantId,
    String traceId,
    String inputHash,
    String attestationStrength
) {

    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");
    private static final Set<String> ATTESTATION_STRENGTHS = Set.of(
        "DECLARED", "RUNTIME_VERIFIED"
    );

    public PushGoldenAiExecution {
        Objects.requireNonNull(receiptId, "receiptId");
        Objects.requireNonNull(principalGrantId, "principalGrantId");
        traceId = required(traceId, "traceId", 255);
        inputHash = required(inputHash, "inputHash", 64)
            .toLowerCase(Locale.ROOT);
        if (!SHA_256.matcher(inputHash).matches()) {
            throw new IllegalArgumentException(
                "inputHash must be a lowercase SHA-256 value"
            );
        }
        attestationStrength = required(
            attestationStrength, "attestationStrength", 24
        ).toUpperCase(Locale.ROOT);
        if (!ATTESTATION_STRENGTHS.contains(attestationStrength)) {
            throw new IllegalArgumentException(
                "attestationStrength must be DECLARED or RUNTIME_VERIFIED"
            );
        }
    }

    private static String required(
        String value,
        String field,
        int maximumLength
    ) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty() || normalized.length() > maximumLength) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }
}
