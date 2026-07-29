package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.text.Normalizer;
import java.util.ArrayList;

public final class PushDeterministicRuleContracts {

    private PushDeterministicRuleContracts() {
    }

    public enum Severity {
        INFO,
        LOW,
        MEDIUM,
        HIGH,
        CRITICAL
    }

    public enum ContentField {
        TITLE,
        DESCRIPTION,
        ROW
    }

    public record RuleContext(
            UUID projectId,
            UUID runId,
            UUID rowId,
            UUID originRowId,
            int rowNumber,
            String userIdHmac,
            NormalizedContent content,
            ProviderLimitProfile providerLimits,
            RecipientLeakProbe recipientLeakProbe
    ) {

        public RuleContext {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(rowId, "rowId");
            Objects.requireNonNull(originRowId, "originRowId");
            if (rowNumber < 1) {
                throw new IllegalArgumentException("rowNumber must be positive");
            }
            if (userIdHmac == null || !userIdHmac.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("userIdHmac must be a SHA-256 HMAC");
            }
            Objects.requireNonNull(content, "content");
            providerLimits = providerLimits == null
                    ? ProviderLimitProfile.unbounded()
                    : providerLimits;
        }

        public RuleContext(
                UUID projectId,
                UUID runId,
                UUID rowId,
                UUID originRowId,
                int rowNumber,
                String userIdHmac,
                NormalizedContent content
        ) {
            this(
                    projectId,
                    runId,
                    rowId,
                    originRowId,
                    rowNumber,
                    userIdHmac,
                    content,
                    ProviderLimitProfile.unbounded(),
                    null
            );
        }

        public RuleContext(
                UUID projectId,
                UUID runId,
                UUID rowId,
                UUID originRowId,
                int rowNumber,
                String userIdHmac,
                NormalizedContent content,
                ProviderLimitProfile providerLimits
        ) {
            this(
                    projectId,
                    runId,
                    rowId,
                    originRowId,
                    rowNumber,
                    userIdHmac,
                    content,
                    providerLimits,
                    null
            );
        }

        @Override
        public String toString() {
            return "RuleContext[projectId=" + projectId
                    + ", runId=" + runId
                    + ", rowId=" + rowId
                    + ", originRowId=" + originRowId
                    + ", rowNumber=" + rowNumber
                    + ", userIdHmac=[REDACTED]"
                    + ", content=[REDACTED_PUSH_CONTENT]"
                    + ", providerLimits=" + providerLimits
                    + ", recipientLeakProbe=" + recipientLeakProbe
                    + "]";
        }
    }

    /**
     * In-memory-only exact matcher. Its string representation is permanently redacted.
     */
    public static final class RecipientLeakProbe {

        private final String canonicalRecipientId;

        public RecipientLeakProbe(String rawRecipientId) {
            if (rawRecipientId == null || rawRecipientId.isBlank()) {
                throw new IllegalArgumentException("recipient identity is required");
            }
            this.canonicalRecipientId = Normalizer.normalize(
                    rawRecipientId,
                    Normalizer.Form.NFC
            );
        }

        public List<Occurrence> findIn(String normalizedContent) {
            String content = Normalizer.normalize(normalizedContent, Normalizer.Form.NFC);
            List<Occurrence> occurrences = new ArrayList<>();
            int fromIndex = 0;
            while (fromIndex <= content.length() - canonicalRecipientId.length()) {
                int start = content.indexOf(canonicalRecipientId, fromIndex);
                if (start < 0) {
                    break;
                }
                int end = start + canonicalRecipientId.length();
                occurrences.add(new Occurrence(
                        content.codePointCount(0, start),
                        content.codePointCount(0, end)
                ));
                fromIndex = start + Math.max(1, canonicalRecipientId.length());
            }
            return List.copyOf(occurrences);
        }

        @Override
        public String toString() {
            return "[REDACTED_RECIPIENT_ID]";
        }

        public record Occurrence(int startCodePoint, int endCodePoint) {

            public Occurrence {
                if (startCodePoint < 0 || endCodePoint <= startCodePoint) {
                    throw new IllegalArgumentException("invalid recipient occurrence");
                }
            }
        }
    }

    public record ProviderLimitProfile(
            String providerFamily,
            String profileVersion,
            Integer titleGraphemeHardMax,
            Integer descriptionGraphemeHardMax,
            Integer titleUtf8ByteHardMax,
            Integer descriptionUtf8ByteHardMax,
            Integer payloadUtf8ByteHardMax,
            Integer titleGraphemeSafeMax,
            Integer descriptionGraphemeSafeMax,
            int payloadFixedUtf8Bytes
    ) {

        public ProviderLimitProfile {
            providerFamily = bounded(providerFamily, "providerFamily").toUpperCase();
            profileVersion = bounded(profileVersion, "profileVersion");
            positive(titleGraphemeHardMax, "titleGraphemeHardMax");
            positive(descriptionGraphemeHardMax, "descriptionGraphemeHardMax");
            positive(titleUtf8ByteHardMax, "titleUtf8ByteHardMax");
            positive(descriptionUtf8ByteHardMax, "descriptionUtf8ByteHardMax");
            positive(payloadUtf8ByteHardMax, "payloadUtf8ByteHardMax");
            positive(titleGraphemeSafeMax, "titleGraphemeSafeMax");
            positive(descriptionGraphemeSafeMax, "descriptionGraphemeSafeMax");
            if (payloadFixedUtf8Bytes < 0) {
                throw new IllegalArgumentException("payloadFixedUtf8Bytes must not be negative");
            }
        }

        public static ProviderLimitProfile unbounded() {
            return new ProviderLimitProfile(
                    "UNSPECIFIED",
                    "provider-limits-unbounded-v1",
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    0
            );
        }
    }

    public record RuleEvidence(
            ContentField field,
            int startCodePoint,
            int endCodePoint,
            String excerptHash
    ) {

        public RuleEvidence {
            Objects.requireNonNull(field, "field");
            if (startCodePoint < 0 || endCodePoint < startCodePoint) {
                throw new IllegalArgumentException("invalid evidence range");
            }
            if (excerptHash == null || !excerptHash.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("excerptHash must be SHA-256");
            }
        }
    }

    public record RuleFinding(
            String ruleCode,
            String ruleVersion,
            Severity severity,
            boolean hardGate,
            boolean requiresHumanReview,
            List<RuleEvidence> evidence,
            String remediationActionCode,
            Map<String, Object> details
    ) {

        public RuleFinding {
            ruleCode = code(ruleCode, "ruleCode");
            ruleVersion = version(ruleVersion, "ruleVersion");
            Objects.requireNonNull(severity, "severity");
            evidence = List.copyOf(evidence == null ? List.of() : evidence);
            remediationActionCode = remediationActionCode == null
                    ? null
                    : code(remediationActionCode, "remediationActionCode");
            details = Map.copyOf(details == null ? Map.of() : details);
        }
    }

    public interface PushDeterministicRule {

        String code();

        String version();

        int order();

        List<RuleFinding> evaluate(RuleContext context);
    }

    private static String code(String value, String name) {
        if (value == null || !value.matches("[A-Z][A-Z0-9_]{1,79}")) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return value;
    }

    private static String version(String value, String name) {
        if (value == null || value.isBlank() || value.length() > 80) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return value.trim();
    }

    private static String bounded(String value, String name) {
        if (value == null || value.isBlank() || value.trim().length() > 80) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return value.trim();
    }

    private static void positive(Integer value, String name) {
        if (value != null && value < 1) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }
}
