package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.PushDeterministicRule;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleContext;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleEvidence;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

@Component
public final class PushUnicodeIntegrityRule implements PushDeterministicRule {

    public static final String CODE = "UNICODE_INTEGRITY_VIOLATION";
    public static final String VERSION = "unicode-integrity-rule-v1";

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public String version() {
        return VERSION;
    }

    @Override
    public int order() {
        return 200;
    }

    @Override
    public List<RuleFinding> evaluate(RuleContext context) {
        List<UnsafeCodePoint> unsafe = new ArrayList<>();
        scan(ContentField.TITLE, context.content().title(), unsafe);
        scan(ContentField.DESCRIPTION, context.content().description(), unsafe);
        if (unsafe.isEmpty()) {
            return List.of();
        }
        boolean invalidUnicode = unsafe.stream()
                .anyMatch(value -> "UNPAIRED_SURROGATE".equals(value.kind()));
        return List.of(new RuleFinding(
                CODE,
                VERSION,
                invalidUnicode ? Severity.CRITICAL : Severity.HIGH,
                invalidUnicode,
                !invalidUnicode,
                unsafe.stream()
                        .map(value -> new RuleEvidence(
                                value.field(),
                                value.startCodePoint(),
                                value.endCodePoint(),
                                value.excerptHash()
                        ))
                        .toList(),
                "FIX_LANGUAGE_OR_GRAMMAR",
                Map.of(
                        "kinds", unsafe.stream()
                                .map(UnsafeCodePoint::kind)
                                .distinct()
                                .sorted()
                                .toList(),
                        "occurrenceCount", unsafe.size()
                )
        ));
    }

    private static void scan(
            ContentField field,
            String value,
            List<UnsafeCodePoint> target
    ) {
        int codePointIndex = 0;
        for (int offset = 0; offset < value.length();) {
            char current = value.charAt(offset);
            if (Character.isSurrogate(current)) {
                if (Character.isHighSurrogate(current)
                        && offset + 1 < value.length()
                        && Character.isLowSurrogate(value.charAt(offset + 1))) {
                    offset += 2;
                    codePointIndex++;
                    continue;
                }
                target.add(new UnsafeCodePoint(
                        field,
                        codePointIndex,
                        codePointIndex + 1,
                        sha256(String.valueOf(current)),
                        "UNPAIRED_SURROGATE"
                ));
                offset++;
                codePointIndex++;
                continue;
            }
            int codePoint = value.codePointAt(offset);
            String kind = unsafeKind(codePoint);
            if (kind != null) {
                target.add(new UnsafeCodePoint(
                        field,
                        codePointIndex,
                        codePointIndex + 1,
                        sha256(new String(Character.toChars(codePoint))),
                        kind
                ));
            }
            offset += Character.charCount(codePoint);
            codePointIndex++;
        }
    }

    private static String unsafeKind(int codePoint) {
        if (Character.getType(codePoint) == Character.CONTROL
                && codePoint != '\t'
                && codePoint != '\n'
                && codePoint != '\r') {
            return "CONTROL_CHARACTER";
        }
        if (codePoint == 0x200B || codePoint == 0x2060) {
            return "INVISIBLE_SEPARATOR";
        }
        if ((codePoint >= 0x202A && codePoint <= 0x202E)
                || (codePoint >= 0x2066 && codePoint <= 0x2069)) {
            return "BIDI_CONTROL";
        }
        return null;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("Could not hash Unicode evidence", exception);
        }
    }

    private record UnsafeCodePoint(
            ContentField field,
            int startCodePoint,
            int endCodePoint,
            String excerptHash,
            String kind
    ) {
    }
}
