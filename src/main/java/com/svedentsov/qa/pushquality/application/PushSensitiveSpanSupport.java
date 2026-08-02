package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleContext;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleEvidence;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

final class PushSensitiveSpanSupport {

    private PushSensitiveSpanSupport() {
    }

    static void forEachField(
            RuleContext context,
            BiConsumer<ContentField, String> consumer
    ) {
        consumer.accept(ContentField.TITLE, context.content().title());
        consumer.accept(ContentField.DESCRIPTION, context.content().description());
    }

    static List<DetectedSpan> stableUnique(List<DetectedSpan> spans) {
        spans.sort(Comparator
                .comparing(DetectedSpan::field)
                .thenComparingInt(DetectedSpan::startCodePoint)
                .thenComparingInt(DetectedSpan::endCodePoint)
                .thenComparing(DetectedSpan::kind));
        Map<String, DetectedSpan> unique = new LinkedHashMap<>();
        for (DetectedSpan span : spans) {
            unique.putIfAbsent(
                    span.field() + ":" + span.startCodePoint() + ":" + span.endCodePoint(),
                    span
            );
        }
        return List.copyOf(unique.values());
    }

    static DetectedSpan span(
            ContentField field,
            String text,
            int startOffset,
            int endOffset,
            String kind
    ) {
        String excerpt = text.substring(startOffset, endOffset);
        return new DetectedSpan(
                field,
                text.codePointCount(0, startOffset),
                text.codePointCount(0, endOffset),
                sha256(excerpt),
                kind
        );
    }

    static List<RuleEvidence> evidence(List<DetectedSpan> spans) {
        return spans.stream()
                .map(span -> new RuleEvidence(
                        span.field(),
                        span.startCodePoint(),
                        span.endCodePoint(),
                        span.excerptHash()
                ))
                .toList();
    }

    static List<String> kinds(List<DetectedSpan> spans) {
        return spans.stream()
                .map(DetectedSpan::kind)
                .distinct()
                .sorted()
                .toList();
    }

    static List<DetectedSpan> mutableSpans() {
        return new ArrayList<>();
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("Could not hash sensitive evidence", exception);
        }
    }

    record DetectedSpan(
            ContentField field,
            int startCodePoint,
            int endCodePoint,
            String excerptHash,
            String kind
    ) {
    }
}
