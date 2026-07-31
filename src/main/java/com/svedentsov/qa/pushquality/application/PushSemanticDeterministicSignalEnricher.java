package com.svedentsov.qa.pushquality.application;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.pushquality.domain
        .PushSemanticOutputContracts.SemanticContentField;

/**
 * Adds bounded, server-authored pre-signals for machine-verifiable semantic
 * slices. The signals are prompt input only: they cannot create a finding,
 * severity, verdict or remediation without the normal model and verifier
 * stages.
 */
public final class PushSemanticDeterministicSignalEnricher {

    public static final String VERSION =
            "push-semantic-deterministic-pre-signals-v1";
    public static final String UNRESOLVED_DEMONSTRATIVE =
            "LANGUAGE_UNRESOLVED_DEMONSTRATIVE";
    public static final String EXPLICIT_TEMPORAL_CONTRADICTION =
            "LANGUAGE_EXPLICIT_TEMPORAL_CONTRADICTION";

    private static final int MAX_SIGNALS = 32;
    private static final Pattern UNRESOLVED_DEMONSTRATIVE_PATTERN =
            Pattern.compile(
                    "(?iu)(?<!\\p{L})(?:сдела(?:й|йте)|выполн(?:и|ите)"
                            + "|проверь(?:те)?|выбер(?:и|ите)"
                            + "|открой(?:те)?)\\s+это(?!\\p{L})"
            );
    private static final Pattern STARTED_PATTERN = Pattern.compile(
            "(?iu)(?<!\\p{L})(?:уже\\s+)?начал(?:ось|ся|ась|ись)?"
                    + "(?!\\p{L})"
    );
    private static final Pattern STARTS_LATER_PATTERN = Pattern.compile(
            "(?iu)(?<!\\p{L})(?:начн(?:е(?:тся|т)|ё(?:тся|т)|утся)"
                    + "(?:\\s+(?:завтра|позже))?"
                    + "|будет\\s+начат(?:о|а|ы)?"
                    + "(?:\\s+(?:завтра|позже))?"
                    + "|стартует(?:\\s+(?:завтра|позже))?)"
                    + "(?!\\p{L})"
    );

    private PushSemanticDeterministicSignalEnricher() {
    }

    public static List<String> enrich(
            List<String> existing,
            String locale,
            String title,
            String description
    ) {
        List<String> requiredExisting = List.copyOf(
                Objects.requireNonNull(existing, "existing")
        );
        String normalizedLocale = Objects.requireNonNull(
                locale,
                "locale"
        ).trim();
        String requiredTitle = requireContent(title);
        String requiredDescription = requireContent(description);
        Set<String> values = new LinkedHashSet<>(requiredExisting);
        if ("ru-RU".equalsIgnoreCase(normalizedLocale)) {
            if (UNRESOLVED_DEMONSTRATIVE_PATTERN
                    .matcher(requiredTitle).find()
                    || UNRESOLVED_DEMONSTRATIVE_PATTERN
                    .matcher(requiredDescription).find()) {
                values.add(UNRESOLVED_DEMONSTRATIVE);
            }
            if (STARTED_PATTERN.matcher(requiredTitle).find()
                    && STARTS_LATER_PATTERN
                    .matcher(requiredDescription).find()) {
                values.add(EXPLICIT_TEMPORAL_CONTRADICTION);
            }
        }
        if (values.size() > MAX_SIGNALS) {
            return requiredExisting;
        }
        return List.copyOf(new ArrayList<>(values));
    }

    public static List<DeterministicEvidenceHint> evidenceHints(
            List<String> signals,
            String locale,
            String title,
            String description
    ) {
        List<String> requiredSignals = List.copyOf(
                Objects.requireNonNull(signals, "signals")
        );
        String normalizedLocale = Objects.requireNonNull(
                locale,
                "locale"
        ).trim();
        String requiredTitle = requireContent(title);
        String requiredDescription = requireContent(description);
        if (!"ru-RU".equalsIgnoreCase(normalizedLocale)) {
            return List.of();
        }
        List<DeterministicEvidenceHint> result = new ArrayList<>();
        if (requiredSignals.contains(UNRESOLVED_DEMONSTRATIVE)) {
            Matcher titleMatch = UNRESOLVED_DEMONSTRATIVE_PATTERN
                    .matcher(requiredTitle);
            Matcher descriptionMatch = UNRESOLVED_DEMONSTRATIVE_PATTERN
                    .matcher(requiredDescription);
            if (titleMatch.find()) {
                result.add(hint(
                        UNRESOLVED_DEMONSTRATIVE,
                        SemanticContentField.TITLE,
                        requiredTitle,
                        titleMatch
                ));
            } else if (descriptionMatch.find()) {
                result.add(hint(
                        UNRESOLVED_DEMONSTRATIVE,
                        SemanticContentField.DESCRIPTION,
                        requiredDescription,
                        descriptionMatch
                ));
            }
        }
        if (requiredSignals.contains(EXPLICIT_TEMPORAL_CONTRADICTION)
                && STARTED_PATTERN.matcher(requiredTitle).find()) {
            Matcher futureMatch = STARTS_LATER_PATTERN
                    .matcher(requiredDescription);
            if (futureMatch.find()) {
                result.add(hint(
                        EXPLICIT_TEMPORAL_CONTRADICTION,
                        SemanticContentField.DESCRIPTION,
                        requiredDescription,
                        futureMatch
                ));
            }
        }
        return List.copyOf(result);
    }

    private static DeterministicEvidenceHint hint(
            String signalCode,
            SemanticContentField field,
            String source,
            Matcher matcher
    ) {
        return new DeterministicEvidenceHint(
                signalCode,
                field,
                source.codePointCount(0, matcher.start()),
                source.codePointCount(0, matcher.end()),
                matcher.group()
        );
    }

    private static String requireContent(String value) {
        return Objects.requireNonNull(value, "content");
    }

    public record DeterministicEvidenceHint(
            String signalCode,
            SemanticContentField field,
            int startCodePoint,
            int endCodePoint,
            String excerpt
    ) {

        public DeterministicEvidenceHint {
            Objects.requireNonNull(signalCode, "signalCode");
            Objects.requireNonNull(field, "field");
            Objects.requireNonNull(excerpt, "excerpt");
        }
    }
}
