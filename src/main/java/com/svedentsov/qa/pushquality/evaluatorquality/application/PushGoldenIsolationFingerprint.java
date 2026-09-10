package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
    .NormalizedContent;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Deterministic, oracle-free exclusion keys shared by every independent
 * Golden dataset in a project.
 */
public final class PushGoldenIsolationFingerprint {

    public static final String SEMANTIC_VERSION =
        "push-golden-semantic-bag-v1";
    public static final String TEMPLATE_VERSION =
        "push-golden-template-family-v1";

    private static final Pattern URL = Pattern.compile(
        "(?iu)\\b(?:https?://|www\\.)\\S+"
    );
    private static final Pattern EMAIL = Pattern.compile(
        "(?iu)\\b[\\p{L}\\p{N}._%+-]+@[\\p{L}\\p{N}.-]+\\.[\\p{L}]{2,}\\b"
    );
    private static final Pattern NUMBER = Pattern.compile(
        "(?iu)(?<![\\p{L}\\p{N}])[-+]?\\d+(?:[.,:/-]\\d+)*(?![\\p{L}\\p{N}])"
    );
    private static final Pattern SPACE = Pattern.compile("\\s+");

    private PushGoldenIsolationFingerprint() {
    }

    /**
     * Order-insensitive token multiset per field. This deliberately catches
     * reordered copies while preserving field ownership and token frequency.
     */
    public static String semanticFingerprint(NormalizedContent content) {
        String canonical = SEMANTIC_VERSION
            + "|TITLE=" + semanticPart(content.title())
            + "|DESCRIPTION=" + semanticPart(content.description())
            + "|INSIGHT_TITLE=" + semanticPart(content.insightTitle())
            + "|INSIGHT_DESCRIPTION="
            + semanticPart(content.insightDescription());
        return sha256(canonical);
    }

    /**
     * Template-family key that ignores URLs, e-mail addresses and numeric
     * parameters but retains the remaining normalized wording and fields.
     */
    public static String templateFamilyFingerprint(
        NormalizedContent content
    ) {
        String canonical = TEMPLATE_VERSION
            + "|TITLE=" + templatePart(content.title())
            + "|DESCRIPTION=" + templatePart(content.description())
            + "|INSIGHT_TITLE=" + templatePart(content.insightTitle())
            + "|INSIGHT_DESCRIPTION="
            + templatePart(content.insightDescription());
        return sha256(canonical);
    }

    private static String semanticPart(String value) {
        if (value == null) {
            return "ABSENT";
        }
        String normalized = PushGoldenOverlapFingerprint.normalize(value);
        List<String> tokens = new ArrayList<>();
        StringBuilder token = new StringBuilder();
        for (int offset = 0; offset < normalized.length();) {
            int codePoint = normalized.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (Character.isLetterOrDigit(codePoint)) {
                token.appendCodePoint(codePoint);
            } else if (!token.isEmpty()) {
                tokens.add(token.toString());
                token.setLength(0);
            }
        }
        if (!token.isEmpty()) {
            tokens.add(token.toString());
        }
        tokens.sort(Comparator.naturalOrder());
        return tokens.size() + ":" + String.join("\u001f", tokens);
    }

    private static String templatePart(String value) {
        if (value == null) {
            return "ABSENT";
        }
        String normalized = PushGoldenOverlapFingerprint.normalize(value);
        normalized = URL.matcher(normalized).replaceAll("<url>");
        normalized = EMAIL.matcher(normalized).replaceAll("<email>");
        normalized = NUMBER.matcher(normalized).replaceAll("<number>");
        normalized = SPACE.matcher(normalized).replaceAll(" ").strip();
        return normalized.getBytes(StandardCharsets.UTF_8).length
            + ":" + normalized;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(
                    value.getBytes(StandardCharsets.UTF_8)
                )
            ).toLowerCase(Locale.ROOT);
        } catch (Exception impossible) {
            throw new IllegalStateException(
                "SHA-256 is unavailable", impossible
            );
        }
    }
}
