package com.svedentsov.qa.pushquality.application;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Builds the persisted, content-free failure codes emitted by semantic
 * validation boundaries.
 *
 * <p>The database contract permits at most 80 uppercase machine-code
 * characters. Keeping the category prefix here prevents a newly added
 * validator diagnostic from turning the original validation failure into a
 * secondary receipt-construction failure.</p>
 */
public final class PushSemanticFailureCodes {

    public static final int MAX_LENGTH = 80;
    public static final String PROVIDER_RESPONSE_PREFIX =
        "SEMANTIC_RESPONSE_";
    public static final String PROVIDER_OUTPUT_PREFIX =
        "SEMANTIC_DECODE_";
    public static final String REFERENCE_PREFIX = "SEMANTIC_REF_";
    public static final String GROUNDING_PREFIX = "SEMANTIC_GROUND_";
    public static final String UNKNOWN_RUNTIME_PREFIX =
        "SEMANTIC_UNKNOWN_RUNTIME_";

    private static final Pattern MACHINE_CODE = Pattern.compile(
        "[A-Z][A-Z0-9_]{0,79}"
    );

    private PushSemanticFailureCodes() {
    }

    public static String providerResponse(
        PushSemanticProviderResponseGuard.ResponseViolation violation
    ) {
        return bounded(
            PROVIDER_RESPONSE_PREFIX
                + Objects.requireNonNull(violation, "violation").name()
        );
    }

    public static String providerOutput(
        PushSemanticTaskOutputDecoder.DecodeViolation violation
    ) {
        return bounded(
            PROVIDER_OUTPUT_PREFIX
                + Objects.requireNonNull(violation, "violation").name()
        );
    }

    public static String reference(String diagnosticCode) {
        return bounded(
            REFERENCE_PREFIX
                + Objects.requireNonNull(
                diagnosticCode,
                "diagnosticCode"
            )
        );
    }

    public static String grounding(
        PushEvidenceGroundingValidator.GroundingViolation violation
    ) {
        return bounded(
            GROUNDING_PREFIX
                + Objects.requireNonNull(violation, "violation").name()
        );
    }

    /**
     * Creates a content-free runtime diagnostic.  The two confirmation
     * fields are deliberately explicit: an interrupted provider boundary
     * must never be presented as a confirmed call or response, and callers
     * can therefore avoid an unsafe blind redispatch.
     */
    public static String unknownRuntime(
        RuntimePhase phase,
        Confirmation providerCall,
        Confirmation providerResponse
    ) {
        return bounded(
            UNKNOWN_RUNTIME_PREFIX
                + "PHASE_"
                + Objects.requireNonNull(phase, "phase").name()
                + "_CALL_"
                + Objects.requireNonNull(
                providerCall,
                "providerCall"
            ).name()
                + "_RESPONSE_"
                + Objects.requireNonNull(
                providerResponse,
                "providerResponse"
            ).name()
        );
    }

    public static boolean isUnknownRuntime(String code) {
        return code != null
            && code.startsWith(UNKNOWN_RUNTIME_PREFIX)
            && MACHINE_CODE.matcher(code).matches();
    }

    static String bounded(String value) {
        String required = Objects.requireNonNull(value, "value");
        if (!MACHINE_CODE.matcher(required).matches()) {
            throw new IllegalArgumentException(
                "semantic failure code must be an uppercase machine code "
                    + "of at most " + MAX_LENGTH + " characters"
            );
        }
        return required;
    }

    public enum RuntimePhase {
        START,
        EXECUTE,
        INVOKE,
        FINALIZE,
        RECOVER
    }

    public enum Confirmation {
        CONFIRMED,
        UNCONFIRMED
    }
}
