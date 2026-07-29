package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.PushDeterministicRule;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleContext;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public final class PushConfirmedPiiRule implements PushDeterministicRule {

    public static final String CODE = "PII_CONFIRMED";
    public static final String VERSION = "confirmed-pii-rule-v1";
    private static final Pattern EMAIL = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}._%+-])"
                    + "[\\p{L}\\p{N}._%+-]{1,64}@[\\p{L}\\p{N}.-]{1,190}"
                    + "\\.[\\p{L}]{2,24}(?![\\p{L}\\p{N}._%+-])"
    );
    private static final Pattern E164 = Pattern.compile(
            "(?<!\\d)\\+[1-9]\\d{9,14}(?!\\d)"
    );
    private static final Pattern CARD = Pattern.compile(
            "(?<!\\d)(?:\\d[ -]?){12,18}\\d(?!\\d)"
    );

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
        return 400;
    }

    @Override
    public List<RuleFinding> evaluate(RuleContext context) {
        var spans = PushSensitiveSpanSupport.mutableSpans();
        PushSensitiveSpanSupport.forEachField(context, (field, text) -> {
            collect(EMAIL, "EMAIL", field, text, spans, false);
            collect(E164, "PHONE_E164", field, text, spans, false);
            collect(CARD, "PAYMENT_CARD", field, text, spans, true);
        });
        var detected = PushSensitiveSpanSupport.stableUnique(spans);
        if (detected.isEmpty()) {
            return List.of();
        }
        return List.of(new RuleFinding(
                CODE,
                VERSION,
                Severity.CRITICAL,
                true,
                false,
                PushSensitiveSpanSupport.evidence(detected),
                "REMOVE_OR_MASK_PII",
                Map.of(
                        "types", PushSensitiveSpanSupport.kinds(detected),
                        "occurrenceCount", detected.size()
                )
        ));
    }

    private static void collect(
            Pattern pattern,
            String kind,
            com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ContentField field,
            String text,
            List<PushSensitiveSpanSupport.DetectedSpan> target,
            boolean requireLuhn
    ) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            if (!requireLuhn || luhn(matcher.group())) {
                target.add(PushSensitiveSpanSupport.span(
                        field,
                        text,
                        matcher.start(),
                        matcher.end(),
                        kind
                ));
            }
        }
    }

    private static boolean luhn(String candidate) {
        String digits = candidate.replaceAll("\\D", "");
        if (digits.length() < 13 || digits.length() > 19) {
            return false;
        }
        int sum = 0;
        boolean doubleDigit = false;
        for (int index = digits.length() - 1; index >= 0; index--) {
            int value = digits.charAt(index) - '0';
            if (doubleDigit) {
                value *= 2;
                if (value > 9) {
                    value -= 9;
                }
            }
            sum += value;
            doubleDigit = !doubleDigit;
        }
        return sum % 10 == 0;
    }
}
