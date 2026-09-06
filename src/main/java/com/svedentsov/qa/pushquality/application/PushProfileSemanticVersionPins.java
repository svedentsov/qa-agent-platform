package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
    .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
    .SemanticVersionSnapshot;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Run-level compatibility pins for configurable profiles.
 *
 * <p>Exact model facts remain per evaluator in its frozen inference manifest.
 * The legacy run columns receive only a source-free aggregate identity, so a
 * profile may safely use several models without pretending that one global
 * model was executed.</p>
 */
public final class PushProfileSemanticVersionPins {

    static final String PROFILE_VERSION =
        "push-profile-observed-inference-v2";

    private PushProfileSemanticVersionPins() {
    }

    public static SemanticVersionSnapshot baseline() {
        return new SemanticVersionSnapshot(
            null, null, null, null
        );
    }

    public static SemanticVersionSnapshot rebase(
        SemanticVersionSnapshot captured,
        ProfileRuntimeSnapshot runtime
    ) {
        SemanticVersionSnapshot base = Objects.requireNonNull(
            captured,
            "captured"
        );
        if (!PushRowSemanticWorkflowFacade
            .usesObservedEvaluatorInference(runtime)) {
            return base;
        }
        return new SemanticVersionSnapshot(
            PushRowSemanticRuntimeService.INITIAL_PROMPT_SET_VERSION,
            PushSemanticRubricContracts.REGISTRY_VERSION,
            PROFILE_VERSION,
            fingerprint(runtime.evaluatorInferenceManifests())
        );
    }

    /** Same immutable full-profile identity at admission and stage planning. */
    static String fingerprint(Map<String, PushSemanticResolvedInferenceManifest.Manifest> manifests) {
        TreeMap<String, String> digests = new TreeMap<>();
        Objects.requireNonNull(manifests, "manifests").forEach((coordinate, manifest) ->
            digests.put(coordinate, manifest.manifestDigest())
        );
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
        digests.forEach((coordinate, manifestDigest) -> {
            update(digest, coordinate);
            update(digest, manifestDigest);
        });
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void update(MessageDigest digest, String value) {
        byte[] bytes = Objects.requireNonNull(value, "version identity")
            .getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES)
            .putInt(bytes.length)
            .array());
        digest.update(bytes);
    }
}
