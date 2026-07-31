package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticRuntimeCapabilityPort.RuntimeFacts;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .GatingMode;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Compares prompt-free Ollama runtime facts with the immutable E0 profile.
 */
@Component
public final class PushSemanticOllamaCapabilityProbe {

    public static final String PROFILE_VERSION =
            "gpt-oss-20b-local-v1";
    public static final String MODEL_NAME = "gpt-oss:20b";
    public static final String RUNTIME_VERSION = "0.18.2";
    public static final String RUNTIME_CONTAINER_IMAGE_DIGEST =
            "sha256:5a5d014aa774f78ebe1340c0d4afc2e35afc12a2c3b34c84e71f78ea20af4ba3";
    public static final String MANIFEST_DIGEST =
            "sha256:17052f91a42e97930aa6e28a6c6c06a983e6a58dbb00434885a0cf5313e376f7";
    public static final String MODEL_CONFIG_DIGEST =
            "sha256:776beb3adb235076157cfea408b8ea2a2d25eae99d7f5da997f607f6b69fa0fa";
    public static final String MODEL_WEIGHTS_DIGEST =
            "sha256:e7b273f9636059a689e3ddcab3716e4f65abe0143ac978e46673ad0e52d09efb";
    public static final String CHAT_TEMPLATE_DIGEST =
            "sha256:fa6710a93d78da62641e192361344be7a8c0a1c3737f139cf89f20ce1626b99c";
    public static final String PARAMETERS_DIGEST =
            "sha256:d8ba2f9a17b3bbdeb5690efaa409b3fcb0b56296a777c7a69c78aa33bbddf182";
    private static final Set<String> CAPABILITIES =
            Set.of("completion", "tools", "thinking");

    private final PushSemanticRuntimeCapabilityPort capabilityPort;

    public PushSemanticOllamaCapabilityProbe(
            PushSemanticRuntimeCapabilityPort capabilityPort
    ) {
        this.capabilityPort = Objects.requireNonNull(
                capabilityPort,
                "capabilityPort"
        );
    }

    public Mono<CapabilityDecision> probe(
            CalibrationStatus currentCalibrationStatus
    ) {
        CalibrationStatus requested = Objects.requireNonNull(
                currentCalibrationStatus,
                "currentCalibrationStatus"
        );
        return capabilityPort.inspect(MODEL_NAME)
                .map(facts -> assess(facts, requested))
                .onErrorReturn(unavailable(ProbeMismatch.PROBE_UNAVAILABLE));
    }

    public Mono<CapabilityDecision> probe() {
        return probe(CalibrationStatus.UNCALIBRATED);
    }

    CapabilityDecision assess(
            RuntimeFacts facts,
            CalibrationStatus currentCalibrationStatus
    ) {
        Objects.requireNonNull(facts, "facts");
        LinkedHashSet<ProbeMismatch> mismatches =
                new LinkedHashSet<>();
        mismatch(
                mismatches,
                RUNTIME_VERSION.equals(facts.runtimeVersion()),
                ProbeMismatch.RUNTIME_VERSION_MISMATCH
        );
        mismatch(
                mismatches,
                MODEL_NAME.equals(facts.modelName()),
                ProbeMismatch.MODEL_MISMATCH
        );
        mismatch(
                mismatches,
                MANIFEST_DIGEST.equals(facts.manifestDigest()),
                ProbeMismatch.MANIFEST_MISMATCH
        );
        mismatch(
                mismatches,
                "gptoss".equals(facts.modelFamily()),
                ProbeMismatch.MODEL_FAMILY_MISMATCH
        );
        mismatch(
                mismatches,
                "20.9B".equals(facts.parameterSize()),
                ProbeMismatch.PARAMETER_SIZE_MISMATCH
        );
        mismatch(
                mismatches,
                "MXFP4".equals(facts.quantization()),
                ProbeMismatch.QUANTIZATION_MISMATCH
        );
        mismatch(
                mismatches,
                facts.nativeContextTokens() == 131072,
                ProbeMismatch.NATIVE_CONTEXT_MISMATCH
        );
        mismatch(
                mismatches,
                CAPABILITIES.equals(facts.capabilities()),
                ProbeMismatch.CAPABILITY_SET_MISMATCH
        );
        String fingerprint = fingerprint(facts);
        if (!mismatches.isEmpty()) {
            return new CapabilityDecision(
                    PROFILE_VERSION,
                    false,
                    CalibrationStatus.UNCALIBRATED,
                    GatingMode.ADVISORY_ONLY,
                    List.copyOf(mismatches),
                    fingerprint
            );
        }
        CalibrationStatus effective =
                currentCalibrationStatus
                        == CalibrationStatus.NOT_APPLICABLE
                        ? CalibrationStatus.UNCALIBRATED
                        : currentCalibrationStatus;
        GatingMode gatingMode =
                effective == CalibrationStatus.CALIBRATED
                        ? GatingMode.AUTOMATIC_GATE_ELIGIBLE
                        : GatingMode.ADVISORY_ONLY;
        return new CapabilityDecision(
                PROFILE_VERSION,
                true,
                effective,
                gatingMode,
                List.of(),
                fingerprint
        );
    }

    private static CapabilityDecision unavailable(
            ProbeMismatch mismatch
    ) {
        return new CapabilityDecision(
                PROFILE_VERSION,
                false,
                CalibrationStatus.UNCALIBRATED,
                GatingMode.ADVISORY_ONLY,
                List.of(mismatch),
                null
        );
    }

    private static void mismatch(
            Set<ProbeMismatch> mismatches,
            boolean matches,
            ProbeMismatch mismatch
    ) {
        if (!matches) {
            mismatches.add(mismatch);
        }
    }

    private static String fingerprint(RuntimeFacts facts) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            update(digest, facts.runtimeVersion());
            update(digest, facts.modelName());
            update(digest, facts.manifestDigest());
            update(digest, facts.modelFamily());
            update(digest, facts.parameterSize());
            update(digest, facts.quantization());
            update(
                    digest,
                    Integer.toString(facts.nativeContextTokens())
            );
            facts.capabilities().stream()
                    .sorted(Comparator.naturalOrder())
                    .forEach(value -> update(digest, value));
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Could not fingerprint Ollama capability facts",
                    exception
            );
        }
    }

    private static void update(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES)
                .putInt(bytes.length)
                .array());
        digest.update(bytes);
    }

    public record CapabilityDecision(
            String profileVersion,
            boolean compatible,
            CalibrationStatus calibrationStatus,
            GatingMode gatingMode,
            List<ProbeMismatch> mismatches,
            String runtimeFingerprint
    ) {

        public CapabilityDecision {
            profileVersion = Objects.requireNonNull(
                    profileVersion,
                    "profileVersion"
            );
            calibrationStatus = Objects.requireNonNull(
                    calibrationStatus,
                    "calibrationStatus"
            );
            gatingMode = Objects.requireNonNull(
                    gatingMode,
                    "gatingMode"
            );
            mismatches = List.copyOf(
                    Objects.requireNonNull(mismatches, "mismatches")
            );
            if (compatible && !mismatches.isEmpty()) {
                throw new IllegalArgumentException(
                        "compatible runtime cannot contain mismatches"
                );
            }
            if (!compatible
                    && (calibrationStatus
                    != CalibrationStatus.UNCALIBRATED
                    || gatingMode != GatingMode.ADVISORY_ONLY)) {
                throw new IllegalArgumentException(
                        "incompatible runtime must fail closed"
                );
            }
        }

        @Override
        public String toString() {
            return "CapabilityDecision[profileVersion="
                    + profileVersion
                    + ", compatible="
                    + compatible
                    + ", calibrationStatus="
                    + calibrationStatus
                    + ", gatingMode="
                    + gatingMode
                    + ", mismatches="
                    + mismatches
                    + ", runtimeFingerprint="
                    + runtimeFingerprint
                    + "]";
        }
    }

    public enum ProbeMismatch {
        PROBE_UNAVAILABLE,
        RUNTIME_VERSION_MISMATCH,
        MODEL_MISMATCH,
        MANIFEST_MISMATCH,
        MODEL_FAMILY_MISMATCH,
        PARAMETER_SIZE_MISMATCH,
        QUANTIZATION_MISMATCH,
        NATIVE_CONTEXT_MISMATCH,
        CAPABILITY_SET_MISMATCH
    }
}
