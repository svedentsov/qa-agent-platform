package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
        .NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .ContentProjection;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .DetailContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .FindingDetail;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts
        .ContentField;

import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Shared masking rules for detail and bulk source-row projections. */
final class PushRowPrivacyProjection {

    private static final String REDACTED = "[REDACTED]";
    private static final Set<String> SENSITIVE_RULES = Set.of(
            "RECIPIENT_ID_EXPOSED",
            "PII_CONFIRMED",
            "PII_CANDIDATE",
            "SECRET_EXPOSED"
    );

    private PushRowPrivacyProjection() {
    }

    static String maskedUserId(String userIdHmac) {
        Objects.requireNonNull(userIdHmac, "userIdHmac");
        if (userIdHmac.length() < 4) {
            throw new IllegalArgumentException("userIdHmac is invalid");
        }
        return "u-***-" + userIdHmac.substring(userIdHmac.length() - 4);
    }

    static boolean hasSensitiveFinding(List<FindingDetail> findings) {
        return findings.stream()
                .map(FindingDetail::ruleCode)
                .anyMatch(SENSITIVE_RULES::contains);
    }

    static Set<ContentField> sensitiveFields(
            List<FindingDetail> findings
    ) {
        EnumSet<ContentField> fields = EnumSet.noneOf(ContentField.class);
        for (FindingDetail finding : findings) {
            if (!SENSITIVE_RULES.contains(finding.ruleCode())) {
                continue;
            }
            JsonNode evidence = finding.evidence();
            if (!evidence.isArray()) {
                continue;
            }
            evidence.forEach(item -> addField(
                    fields,
                    item.path("field").asText("")
            ));
        }
        return effectiveSensitiveFields(
                hasSensitiveFinding(findings),
                fields
        );
    }

    static Set<ContentField> effectiveSensitiveFields(
            boolean hasSensitiveFinding,
            Set<ContentField> fields
    ) {
        if (!hasSensitiveFinding) {
            return Set.of();
        }
        if (fields == null || fields.isEmpty()) {
            return Set.of(ContentField.TITLE, ContentField.DESCRIPTION);
        }
        return Set.copyOf(fields);
    }

    static ContentProjection contentProjection(
            NormalizedContent content,
            DetailContentVisibility visibility,
            Set<ContentField> sensitiveFields
    ) {
        if (visibility == DetailContentVisibility.EXPIRED
                || content == null) {
            return null;
        }
        if (visibility == DetailContentVisibility.FULL) {
            return new ContentProjection(
                    content.title(),
                    content.description()
            );
        }
        Set<ContentField> fields = Set.copyOf(sensitiveFields);
        return new ContentProjection(
                fields.contains(ContentField.TITLE)
                        ? REDACTED
                        : content.title(),
                fields.contains(ContentField.DESCRIPTION)
                        ? REDACTED
                        : content.description()
        );
    }

    static ContentProjection contentProjection(
            NormalizedContent content,
            DetailContentVisibility visibility,
            List<FindingDetail> findings
    ) {
        var evidence = JsonNodeFactory.instance.arrayNode();
        for (FindingDetail finding : findings) {
            if (SENSITIVE_RULES.contains(finding.ruleCode())
                    && finding.evidence().isArray()) {
                finding.evidence().forEach(evidence::add);
            }
        }
        return contentProjection(content, visibility, evidence);
    }

    /**
     * Keeps product text available to authorized project users while replacing
     * only the exact sensitive spans recorded by deterministic findings.
     */
    static ContentProjection contentProjection(
            NormalizedContent content,
            DetailContentVisibility visibility,
            JsonNode sensitiveEvidence
    ) {
        if (visibility == DetailContentVisibility.EXPIRED || content == null) {
            return null;
        }
        if (visibility == DetailContentVisibility.FULL) {
            return new ContentProjection(content.title(), content.description());
        }
        return new ContentProjection(
                redactSpans(content.title(), ContentField.TITLE, sensitiveEvidence),
                redactSpans(
                        content.description(),
                        ContentField.DESCRIPTION,
                        sensitiveEvidence
                )
        );
    }

    private static String redactSpans(
            String value,
            ContentField field,
            JsonNode evidence
    ) {
        if (value == null || evidence == null || !evidence.isArray()) {
            return value;
        }
        int codePoints = value.codePointCount(0, value.length());
        var spans = new java.util.ArrayList<int[]>();
        for (JsonNode item : evidence) {
            if (!field.name().equals(item.path("field").asText())) {
                continue;
            }
            int start = item.path("startCodePoint").asInt(-1);
            int end = item.path("endCodePoint").asInt(-1);
            if (start >= 0 && end > start && end <= codePoints) {
                spans.add(new int[]{start, end});
            }
        }
        if (spans.isEmpty()) {
            return value;
        }
        spans.sort(java.util.Comparator.comparingInt(span -> span[0]));
        StringBuilder result = new StringBuilder(value.length());
        int cursor = 0;
        for (int[] span : spans) {
            int start = Math.max(cursor, span[0]);
            if (start >= span[1]) {
                continue;
            }
            result.append(substringByCodePoints(value, cursor, start));
            result.append(REDACTED);
            cursor = span[1];
        }
        result.append(substringByCodePoints(value, cursor, codePoints));
        return result.toString();
    }

    private static String substringByCodePoints(String value, int start, int end) {
        return value.substring(
                value.offsetByCodePoints(0, start),
                value.offsetByCodePoints(0, end)
        );
    }

    private static void addField(
            Set<ContentField> fields,
            String field
    ) {
        if (ContentField.TITLE.name().equals(field)) {
            fields.add(ContentField.TITLE);
        } else if (ContentField.DESCRIPTION.name().equals(field)) {
            fields.add(ContentField.DESCRIPTION);
        }
    }
}
