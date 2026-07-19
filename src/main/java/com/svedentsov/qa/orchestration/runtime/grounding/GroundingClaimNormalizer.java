package com.svedentsov.qa.orchestration.runtime.grounding;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;

/** The single server-side canonicalization rule for comparable structured claims. */
final class GroundingClaimNormalizer {

    static final String CURRENT_RULE_VERSION = "grounding-v1";

    private GroundingClaimNormalizer() {
    }

    static GroundingClaim normalize(
            GroundingComparisonScope comparisonScope,
            GroundingValueType valueType,
            String claimKey,
            String rawValue
    ) {
        GroundingComparisonScope scope = Objects.requireNonNull(
                comparisonScope,
                "comparisonScope"
        );
        GroundingValueType type = Objects.requireNonNull(valueType, "valueType");
        String key = bounded(canonicalText(claimKey), "claimKey", 240);
        String value = canonicalValue(type, rawValue);
        String fingerprint = expectedFingerprint(
                scope,
                type,
                CURRENT_RULE_VERSION,
                key,
                value
        );
        return GroundingClaim.canonical(
                scope,
                type,
                CURRENT_RULE_VERSION,
                key,
                value,
                fingerprint
        );
    }

    static String expectedFingerprint(
            GroundingComparisonScope scope,
            GroundingValueType type,
            String ruleVersion,
            String claimKey,
            String normalizedValue
    ) {
        return sha256(String.join(
                "\u001f",
                scope.name(),
                type.name(),
                ruleVersion,
                claimKey,
                normalizedValue
        ));
    }

    static String canonicalText(String value) {
        String normalized = Normalizer.normalize(
                Objects.requireNonNull(value, "value"),
                Normalizer.Form.NFKC
        );
        return normalized.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    static String canonicalValue(GroundingValueType valueType, String rawValue) {
        String text = canonicalText(rawValue);
        try {
            String value = switch (valueType) {
                case TEXT -> text;
                case IDENTIFIER -> {
                    if (!text.matches("^[a-z0-9._:/-]+$")) {
                        throw new IllegalArgumentException(
                                "identifier claim contains unsupported characters"
                        );
                    }
                    yield text;
                }
                case NUMBER -> new BigDecimal(text).stripTrailingZeros().toPlainString();
                case BOOLEAN -> switch (text) {
                    case "true" -> "true";
                    case "false" -> "false";
                    default -> throw new IllegalArgumentException("boolean claim must be true or false");
                };
                case DATE -> normalizeDate(text);
            };
            return bounded(value, "normalizedValue", 2000);
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("number claim is invalid", error);
        }
    }

    private static String normalizeDate(String value) {
        try {
            return Instant.parse(value).toString();
        } catch (DateTimeParseException ignored) {
            try {
                return OffsetDateTime.parse(value).toInstant().toString();
            } catch (DateTimeParseException second) {
                try {
                    return LocalDate.parse(value).toString();
                } catch (DateTimeParseException third) {
                    throw new IllegalArgumentException("date claim must be ISO-8601", third);
                }
            }
        }
    }

    private static String bounded(String value, String name, int maxLength) {
        if (value.isEmpty() || value.length() > maxLength) {
            throw new IllegalArgumentException(name + " must contain 1.." + maxLength + " characters");
        }
        return value;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256")
                            .digest(value.getBytes(StandardCharsets.UTF_8))
            );
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }
}
