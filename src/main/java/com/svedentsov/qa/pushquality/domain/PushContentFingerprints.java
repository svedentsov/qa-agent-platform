package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.text.Normalizer;

public final class PushContentFingerprints {

    public static final String CONTENT_HASH_VERSION = "push-content-hash-v2";
    public static final String NORMALIZATION_VERSION = "push-content-normalization-v2";
    public static final String INSIGHT_HASH_VERSION = "push-insight-hash-v1";
    public static final String CACHE_KEY_VERSION = "push-evaluation-cache-key-v2";

    private PushContentFingerprints() {
    }

    public static String normalizedContentHash(NormalizedContent content) {
        MessageDigest digest = sha256();
        update(digest, CONTENT_HASH_VERSION);
        updateField(digest, "TITLE", content.title());
        updateField(digest, "DESCRIPTION", content.description());
        updateField(digest, "INSIGHT_TITLE", content.insightTitle());
        updateField(digest, "INSIGHT_DESCRIPTION", content.insightDescription());
        return hex(digest.digest());
    }

    public static String insightHash(NormalizedContent content) {
        if (!content.hasInsight()) {
            return null;
        }
        MessageDigest digest = sha256();
        update(digest, INSIGHT_HASH_VERSION);
        updateField(digest, "INSIGHT_TITLE", content.insightTitle());
        updateField(digest, "INSIGHT_DESCRIPTION", content.insightDescription());
        return hex(digest.digest());
    }

    public static String evaluationCacheKey(
        UUID projectId,
        String contentHash,
        String configFingerprint,
        String semanticTaskType,
        Map<String, String> versionedComponents
    ) {
        if (projectId == null) {
            throw new IllegalArgumentException("projectId is required");
        }
        requireHash(contentHash, "contentHash");
        requireHash(configFingerprint, "configFingerprint");
        String task = bounded(semanticTaskType, "semanticTaskType", 80);
        TreeMap<String, String> canonical = new TreeMap<>();
        if (versionedComponents != null) {
            versionedComponents.forEach((key, value) -> {
                String canonicalKey = bounded(key, "component key", 80).toUpperCase();
                if (!canonicalKey.matches("[A-Z][A-Z0-9_]{1,79}")) {
                    throw new IllegalArgumentException("cache component key is invalid");
                }
                String previous = canonical.put(
                    canonicalKey,
                    bounded(value, "component value", 320)
                );
                if (previous != null) {
                    throw new IllegalArgumentException("duplicate cache component key");
                }
            });
        }
        MessageDigest digest = sha256();
        update(digest, CACHE_KEY_VERSION);
        update(digest, projectId.toString());
        update(digest, contentHash);
        update(digest, configFingerprint);
        update(digest, task.toUpperCase());
        canonical.forEach((key, value) -> {
            update(digest, key);
            update(digest, value);
        });
        return hex(digest.digest());
    }

    private static void update(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        digest.update(bytes);
    }

    private static void updateField(
        MessageDigest digest,
        String field,
        String value
    ) {
        update(digest, field);
        update(digest, value == null ? "ABSENT" : "PRESENT");
        if (value != null) {
            update(digest, Normalizer.normalize(value, Normalizer.Form.NFC));
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static String hex(byte[] value) {
        return HexFormat.of().formatHex(value);
    }

    private static void requireHash(String value, String name) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(name + " must be lowercase SHA-256");
        }
    }

    private static String bounded(String value, String name, int maxLength) {
        if (value == null || value.isBlank() || value.trim().length() > maxLength) {
            throw new IllegalArgumentException(name + " is required and bounded");
        }
        return value.trim();
    }
}
