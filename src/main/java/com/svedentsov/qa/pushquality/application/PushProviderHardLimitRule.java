package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ProviderLimitProfile;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.PushDeterministicRule;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleContext;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleEvidence;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushUnicodeTextMetrics;
import com.svedentsov.qa.pushquality.domain.PushUnicodeTextMetrics.Measurement;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public final class PushProviderHardLimitRule implements PushDeterministicRule {

    public static final String CODE = "PROVIDER_HARD_LIMIT_EXCEEDED";
    public static final String VERSION = "provider-hard-limit-rule-v1";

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
        return 210;
    }

    @Override
    public List<RuleFinding> evaluate(RuleContext context) {
        ProviderLimitProfile limits = context.providerLimits();
        Measurement title = PushUnicodeTextMetrics.measure(context.content().title());
        Measurement description = PushUnicodeTextMetrics.measure(
                context.content().description()
        );
        List<Map<String, Object>> violations = new ArrayList<>();
        Set<ContentField> affected = new LinkedHashSet<>();
        exceed(
                "TITLE_GRAPHEMES",
                title.graphemes(),
                limits.titleGraphemeHardMax(),
                ContentField.TITLE,
                violations,
                affected
        );
        exceed(
                "DESCRIPTION_GRAPHEMES",
                description.graphemes(),
                limits.descriptionGraphemeHardMax(),
                ContentField.DESCRIPTION,
                violations,
                affected
        );
        exceed(
                "TITLE_UTF8_BYTES",
                title.utf8Bytes(),
                limits.titleUtf8ByteHardMax(),
                ContentField.TITLE,
                violations,
                affected
        );
        exceed(
                "DESCRIPTION_UTF8_BYTES",
                description.utf8Bytes(),
                limits.descriptionUtf8ByteHardMax(),
                ContentField.DESCRIPTION,
                violations,
                affected
        );
        int payloadBytes = Math.addExact(
                limits.payloadFixedUtf8Bytes(),
                Math.addExact(title.utf8Bytes(), description.utf8Bytes())
        );
        if (limits.payloadUtf8ByteHardMax() != null
                && payloadBytes > limits.payloadUtf8ByteHardMax()) {
            violations.add(Map.of(
                    "metric", "PAYLOAD_UTF8_BYTES",
                    "actual", payloadBytes,
                    "limit", limits.payloadUtf8ByteHardMax()
            ));
            affected.add(ContentField.TITLE);
            affected.add(ContentField.DESCRIPTION);
        }
        if (violations.isEmpty()) {
            return List.of();
        }
        return List.of(new RuleFinding(
                CODE,
                VERSION,
                Severity.CRITICAL,
                true,
                false,
                affected.stream()
                        .map(field -> evidence(context, field))
                        .toList(),
                "SHORTEN_TO_PROVIDER_LIMIT",
                Map.of(
                        "providerFamily", limits.providerFamily(),
                        "providerProfileVersion", limits.profileVersion(),
                        "violations", List.copyOf(violations)
                )
        ));
    }

    private static void exceed(
            String metric,
            int actual,
            Integer limit,
            ContentField field,
            List<Map<String, Object>> violations,
            Set<ContentField> affected
    ) {
        if (limit != null && actual > limit) {
            violations.add(Map.of(
                    "metric", metric,
                    "actual", actual,
                    "limit", limit
            ));
            affected.add(field);
        }
    }

    static RuleEvidence evidence(RuleContext context, ContentField field) {
        String value = field == ContentField.TITLE
                ? context.content().title()
                : context.content().description();
        return new RuleEvidence(
                field,
                0,
                value.codePointCount(0, value.length()),
                sha256(value)
        );
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("Could not hash provider evidence", exception);
        }
    }
}
