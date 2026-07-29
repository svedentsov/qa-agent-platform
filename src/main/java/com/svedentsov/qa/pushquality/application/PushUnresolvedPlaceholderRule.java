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
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public final class PushUnresolvedPlaceholderRule implements PushDeterministicRule {

    public static final String CODE = "UNRESOLVED_PLACEHOLDER";
    public static final String VERSION = "placeholder-rule-v1";

    private static final List<PlaceholderPattern> PATTERNS = List.of(
            new PlaceholderPattern(
                    "MUSTACHE",
                    Pattern.compile("\\{\\{[^{}\\r\\n]{0,128}}}")
            ),
            new PlaceholderPattern(
                    "DOLLAR_BRACE",
                    Pattern.compile("\\$\\{[^{}\\r\\n]{0,128}}")
            ),
            new PlaceholderPattern(
                    "PERCENT_TOKEN",
                    Pattern.compile("%[A-Z][A-Z0-9_]{1,63}%")
            ),
            new PlaceholderPattern(
                    "OBJECT_STRINGIFICATION",
                    Pattern.compile("(?iu)\\[object\\s+object]")
            ),
            new PlaceholderPattern(
                    "NULLISH_LITERAL",
                    Pattern.compile(
                            "(?iu)(?<![\\p{L}\\p{N}_])(null|undefined)"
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
        return 100;
    }

    @Override
    public List<RuleFinding> evaluate(RuleContext context) {
        List<DetectedPlaceholder> detected = new ArrayList<>();
        detect(ContentField.TITLE, context.content().title(), detected);
        detect(ContentField.DESCRIPTION, context.content().description(), detected);
        if (detected.isEmpty()) {
            return List.of();
        }
        detected.sort(Comparator
                .comparing(DetectedPlaceholder::field)
                .thenComparingInt(DetectedPlaceholder::startCodePoint)
                .thenComparing(DetectedPlaceholder::kind));

        Map<String, DetectedPlaceholder> unique = new LinkedHashMap<>();
        for (DetectedPlaceholder placeholder : detected) {
            String key = placeholder.field() + ":" + placeholder.startCodePoint()
                    + ":" + placeholder.endCodePoint();
            unique.putIfAbsent(key, placeholder);
        }
        List<DetectedPlaceholder> occurrences = List.copyOf(unique.values());
        List<RuleEvidence> evidence = occurrences.stream()
                .map(placeholder -> new RuleEvidence(
                        placeholder.field(),
                        placeholder.startCodePoint(),
                        placeholder.endCodePoint(),
                        placeholder.excerptHash()
                ))
                .toList();
        return List.of(new RuleFinding(
                CODE,
                VERSION,
                Severity.CRITICAL,
                true,
                false,
                evidence,
                "REPLACE_PLACEHOLDER",
                Map.of(
                        "occurrenceCount", occurrences.size(),
                        "kinds", occurrences.stream()
                                .map(DetectedPlaceholder::kind)
                                .distinct()
                                .sorted()
                                .toList()
                )
        ));
    }

    private static void detect(
            ContentField field,
            String text,
            List<DetectedPlaceholder> target
    ) {
        for (PlaceholderPattern candidate : PATTERNS) {
            Matcher matcher = candidate.pattern().matcher(text);
            while (matcher.find()) {
                String excerpt = matcher.group();
                target.add(new DetectedPlaceholder(
                        field,
                        text.codePointCount(0, matcher.start()),
                        text.codePointCount(0, matcher.end()),
                        sha256(excerpt),
                        candidate.kind()
                ));
            }
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("Could not hash placeholder evidence", exception);
        }
    }

    private record PlaceholderPattern(String kind, Pattern pattern) {
    }

    private record DetectedPlaceholder(
            ContentField field,
            int startCodePoint,
            int endCodePoint,
            String excerptHash,
            String kind
    ) {
    }
}
