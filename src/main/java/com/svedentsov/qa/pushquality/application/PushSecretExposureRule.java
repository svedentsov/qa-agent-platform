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
public final class PushSecretExposureRule implements PushDeterministicRule {

    public static final String CODE = "SECRET_EXPOSED";
    public static final String VERSION = "secret-exposure-rule-v1";
    private static final List<SecretPattern> PATTERNS = List.of(
            new SecretPattern(
                    "JWT",
                    Pattern.compile(
                            "(?<![A-Za-z0-9_-])[A-Za-z0-9_-]{10,}\\."
                                    + "[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}"
                                    + "(?![A-Za-z0-9_-])"
                    )
            ),
            new SecretPattern(
                    "OPENAI_STYLE_KEY",
                    Pattern.compile("(?<![A-Za-z0-9])sk-[A-Za-z0-9_-]{20,}")
            ),
            new SecretPattern(
                    "GITHUB_TOKEN",
                    Pattern.compile("(?<![A-Za-z0-9])gh[pousr]_[A-Za-z0-9]{20,}")
            ),
            new SecretPattern(
                    "AWS_ACCESS_KEY",
                    Pattern.compile("(?<![A-Z0-9])AKIA[A-Z0-9]{16}(?![A-Z0-9])")
            )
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
        return 410;
    }

    @Override
    public List<RuleFinding> evaluate(RuleContext context) {
        var spans = PushSensitiveSpanSupport.mutableSpans();
        PushSensitiveSpanSupport.forEachField(context, (field, text) -> {
            for (SecretPattern candidate : PATTERNS) {
                Matcher matcher = candidate.pattern().matcher(text);
                while (matcher.find()) {
                    spans.add(PushSensitiveSpanSupport.span(
                            field,
                            text,
                            matcher.start(),
                            matcher.end(),
                            candidate.kind()
                    ));
                }
            }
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

    private record SecretPattern(String kind, Pattern pattern) {
    }
}
