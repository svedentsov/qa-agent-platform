package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidence.Projection;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;

/** Server-side derivation, with no raw fields or token strings in the stored evidence.
 * Integrity verification is not proof of provenance: only trusted server builders may write it.
 * Retention of this derived evidence requires its own explicit retention policy.
 */
public final class PushGoldenIsolationEvidenceBuilder {
    public static final String ALGORITHM_BUNDLE_VERSION = "push-golden-isolation-evidence-v1";
    public static final String FEATURE_ID_VERSION = "push-golden-near-feature-id-v1";
    public static final String PROJECTION_VERSION = "push-golden-input-projection-v1";
    public static final int MAX_FIELD_CHARACTERS = 1_000_000;
    public static final int MAX_NEAR_FEATURES = 100_000;

    private PushGoldenIsolationEvidenceBuilder() { }

    public static PushGoldenIsolationEvidence build(UUID projectId, NormalizedContent content) {
        require(projectId != null && content != null);
        checkContent(content);
        Projection full = project(projectId, content);
        Projection push = content.hasInsight()
            ? project(projectId, new NormalizedContent(content.title(), content.description(), null, null))
            : full;
        Projection insight = content.hasInsight()
            ? project(projectId, new NormalizedContent("", "", content.insightTitle(), content.insightDescription()))
            : null;
        var unsigned = new PushGoldenIsolationEvidence(projectId, full.exact(),
            ALGORITHM_BUNDLE_VERSION, null, full, push, insight);
        return verify(new PushGoldenIsolationEvidence(projectId, full.exact(),
            ALGORITHM_BUNDLE_VERSION, digest(unsigned), full, push, insight));
    }

    public static PushGoldenIsolationEvidence verify(PushGoldenIsolationEvidence evidence) {
        require(evidence != null);
        require(evidence.projectId() != null);
        require(ALGORITHM_BUNDLE_VERSION.equals(evidence.algorithmBundleVersion()));
        checkHash(evidence.fullContentHash());
        checkHash(evidence.evidenceHash());
        checkProjection(evidence.full());
        checkProjection(evidence.push());
        require(evidence.fullContentHash().equals(evidence.full().exact()));
        if (evidence.insight() == null) {
            require(evidence.full().equals(evidence.push()));
        } else {
            checkProjection(evidence.insight());
            require(!evidence.full().exact().equals(evidence.push().exact()));
        }
        require(digest(evidence).equals(evidence.evidenceHash()));
        return evidence;
    }

    public static Set<String> nearFeatureIds(UUID projectId, NormalizedContent content) {
        require(projectId != null && content != null);
        checkContent(content);
        Set<String> features = PushGoldenOverlapFingerprint.features(content);
        require(features.size() <= MAX_NEAR_FEATURES);
        Set<String> ids = new HashSet<>();
        for (String feature : features) {
            MessageDigest digest = sha256();
            add(digest, "PUSH_GOLDEN_ISOLATION_NEAR_FEATURE");
            add(digest, FEATURE_ID_VERSION);
            add(digest, PushGoldenOverlapFingerprint.NORMALIZATION_VERSION);
            add(digest, PushGoldenOverlapFingerprint.NEAR_MATCH_ALGORITHM);
            add(digest, projectId.toString());
            add(digest, feature);
            require(ids.add(HexFormat.of().formatHex(digest.digest())));
        }
        return Set.copyOf(ids);
    }

    private static Projection project(UUID projectId, NormalizedContent content) {
        return new Projection(PushContentFingerprints.normalizedContentHash(content),
            PushGoldenOverlapFingerprint.normalizedHash(content),
            PushGoldenIsolationFingerprint.semanticFingerprint(content),
            PushGoldenIsolationFingerprint.templateFamilyFingerprint(content),
            nearFeatureIds(projectId, content));
    }

    private static void checkContent(NormalizedContent content) {
        checkField(content.title());
        checkField(content.description());
        checkField(content.insightTitle());
        checkField(content.insightDescription());
    }

    private static void checkField(String value) {
        require(value == null || value.length() <= MAX_FIELD_CHARACTERS);
    }

    private static void checkProjection(Projection projection) {
        require(projection != null);
        checkHash(projection.exact());
        checkHash(projection.normalized());
        checkHash(projection.semantic());
        checkHash(projection.template());
        require(projection.nearFeatureIds() != null
            && projection.nearFeatureIds().size() <= MAX_NEAR_FEATURES);
        projection.nearFeatureIds().forEach(PushGoldenIsolationEvidenceBuilder::checkHash);
    }

    private static void checkHash(String value) {
        require(value != null && value.length() == 64);
        // Millions of derived feature IDs are verified during a project audit.
        // Avoid compiling a regex for every ID; the accepted alphabet is exact.
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            require(character >= '0' && character <= '9' || character >= 'a' && character <= 'f');
        }
    }

    private static String digest(PushGoldenIsolationEvidence evidence) {
        MessageDigest digest = sha256();
        add(digest, "PUSH_GOLDEN_ISOLATION_EVIDENCE");
        add(digest, ALGORITHM_BUNDLE_VERSION);
        add(digest, PROJECTION_VERSION);
        add(digest, FEATURE_ID_VERSION);
        add(digest, PushContentFingerprints.CONTENT_HASH_VERSION);
        add(digest, PushContentFingerprints.NORMALIZATION_VERSION);
        add(digest, PushGoldenOverlapFingerprint.NORMALIZATION_VERSION);
        add(digest, PushGoldenOverlapFingerprint.NEAR_MATCH_ALGORITHM);
        add(digest, Double.toString(PushGoldenOverlapFingerprint.NEAR_MATCH_THRESHOLD));
        add(digest, PushGoldenIsolationFingerprint.SEMANTIC_VERSION);
        add(digest, PushGoldenIsolationFingerprint.TEMPLATE_VERSION);
        add(digest, evidence.projectId().toString());
        add(digest, evidence.fullContentHash());
        addProjection(digest, "FULL", evidence.full());
        addProjection(digest, "PUSH", evidence.push());
        addProjection(digest, "INSIGHT", evidence.insight());
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void addProjection(MessageDigest digest, String kind, Projection projection) {
        add(digest, kind);
        add(digest, projection == null ? "ABSENT" : "PRESENT");
        if (projection == null) return;
        add(digest, projection.exact());
        add(digest, projection.normalized());
        add(digest, projection.semantic());
        add(digest, projection.template());
        add(digest, Integer.toString(projection.nearFeatureIds().size()));
        projection.nearFeatureIds().stream().sorted().forEach(value -> add(digest, value));
    }

    private static void add(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        digest.update(bytes);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("GOLDEN_ISOLATION_EVIDENCE_INVALID");
    }
}
