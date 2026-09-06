package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class PushGoldenOverlapFingerprint {

    public static final String NORMALIZATION_VERSION =
        "push-golden-overlap-normalization-v1";
    public static final String NEAR_MATCH_ALGORITHM =
        "token-bigram-jaccard-v1";
    public static final double NEAR_MATCH_THRESHOLD = 0.85;

    private PushGoldenOverlapFingerprint() {
    }

    public static String normalizedHash(NormalizedContent content) {
        String canonical = NORMALIZATION_VERSION
            + "|TITLE=" + part(content.title())
            + "|DESCRIPTION=" + part(content.description())
            + "|INSIGHT_TITLE=" + part(content.insightTitle())
            + "|INSIGHT_DESCRIPTION=" + part(content.insightDescription());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    public static double similarity(
        NormalizedContent left,
        NormalizedContent right
    ) {
        return similarity(features(left), features(right));
    }

    static double similarity(Set<String> first, Set<String> second) {
        if (first.equals(second)) {
            return 1.0;
        }
        if (first.isEmpty() || second.isEmpty()) {
            return 0.0;
        }
        Set<String> smaller = first.size() <= second.size() ? first : second;
        Set<String> larger = smaller == first ? second : first;
        int intersection = 0;
        for (String feature : smaller) {
            if (larger.contains(feature)) intersection++;
        }
        return (double) intersection
            / (first.size() + second.size() - intersection);
    }

    static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String source = Normalizer.normalize(value, Normalizer.Form.NFC)
            .toLowerCase(Locale.ROOT);
        StringBuilder result = new StringBuilder(source.length());
        boolean pendingSpace = false;
        for (int offset = 0; offset < source.length();) {
            int codePoint = source.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (Character.isWhitespace(codePoint)) {
                pendingSpace = result.length() > 0;
                continue;
            }
            if (pendingSpace) {
                result.append(' ');
                pendingSpace = false;
            }
            result.appendCodePoint(codePoint);
        }
        return result.toString().strip();
    }

    private static String part(String value) {
        if (value == null) {
            return "-1:";
        }
        String normalized = normalize(value);
        return normalized.getBytes(StandardCharsets.UTF_8).length
            + ":" + normalized;
    }

    static Set<String> features(NormalizedContent content) {
        List<String> tokens = new ArrayList<>();
        appendTokens(tokens, content.title());
        appendTokens(tokens, content.description());
        appendTokens(tokens, content.insightTitle());
        appendTokens(tokens, content.insightDescription());
        Set<String> result = new HashSet<>();
        for (int index = 0; index < tokens.size(); index++) {
            result.add("u:" + tokens.get(index));
            if (index > 0) {
                result.add("b:" + tokens.get(index - 1)
                    + '\u001f' + tokens.get(index));
            }
        }
        return Set.copyOf(result);
    }

    private static void appendTokens(List<String> target, String value) {
        String normalized = normalize(value);
        if (normalized == null || normalized.isEmpty()) {
            return;
        }
        StringBuilder token = new StringBuilder();
        for (int offset = 0; offset < normalized.length();) {
            int codePoint = normalized.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (Character.isLetterOrDigit(codePoint)) {
                token.appendCodePoint(codePoint);
            } else if (!token.isEmpty()) {
                target.add(token.toString());
                token.setLength(0);
            }
        }
        if (!token.isEmpty()) {
            target.add(token.toString());
        }
    }
}
