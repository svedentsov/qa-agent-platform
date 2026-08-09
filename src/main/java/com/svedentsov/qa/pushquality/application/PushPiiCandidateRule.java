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
public final class PushPiiCandidateRule implements PushDeterministicRule {

    public static final String CODE = "PII_CANDIDATE";
    public static final String VERSION = "pii-candidate-rule-v2";
    private static final String REFERENCE_TOKEN =
            "[\\p{L}\\p{N}][\\p{L}\\p{N}-]{3,31}";
    private static final List<CandidatePattern> PATTERNS = List.of(
            new CandidatePattern(
                    "PHONE_LOCAL",
                    Pattern.compile("(?<!\\d)(?:8|7)[ ()-]*\\d(?:[ ()-]*\\d){9}(?!\\d)")
            ),
            new CandidatePattern(
                    "ORDER_OR_ACCOUNT_REFERENCE",
                    Pattern.compile(
                            "(?iu)(?<![\\p{L}\\p{N}_])"
                                    + "(?:заказ|сч[её]т|карта|order|account)"
                                    + "\\s*(?:"
                                    + "(?:№|#|:|no\\.?(?![\\p{L}\\p{N}_]))\\s*"
                                    + REFERENCE_TOKEN
                                    + "|(?=[\\p{L}-]*\\p{N})"
                                    + REFERENCE_TOKEN
                                    + ")"
                                    + "(?![\\p{L}\\p{N}_-])"
                    )
            ),
            new CandidatePattern(
                    "POSTAL_ADDRESS",
                    Pattern.compile(
                            "(?iu)(?<![\\p{L}\\p{N}_])"
                                    + "(?:улица|ул\\.|проспект|пр-т|street|address)"
                                    + "\\s+[\\p{L}0-9 .'-]{3,80}"
                    )
            ),
            new CandidatePattern(
                    "SENSITIVE_CONTEXT",
                    Pattern.compile(
                            "(?iu)(?<![\\p{L}\\p{N}_])"
                                    + "(?:диагноз|лечение|кредит|задолженность|"
                                    + "религия|беременность|diagnosis|debt|pregnancy)"
                                    + "(?![\\p{L}\\p{N}_])"
                    )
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
        return 420;
    }

    @Override
    public List<RuleFinding> evaluate(RuleContext context) {
        var spans = PushSensitiveSpanSupport.mutableSpans();
        PushSensitiveSpanSupport.forEachField(context, (field, text) -> {
            for (CandidatePattern candidate : PATTERNS) {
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
                Severity.HIGH,
                false,
                true,
                PushSensitiveSpanSupport.evidence(detected),
                "REMOVE_OR_MASK_PII",
                Map.of(
                        "types", PushSensitiveSpanSupport.kinds(detected),
                        "occurrenceCount", detected.size()
                )
        ));
    }

    private record CandidatePattern(String kind, Pattern pattern) {
    }
}
