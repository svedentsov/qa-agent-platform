package com.svedentsov.qa.orchestration.runtime.grounding;

import java.util.Locale;
import java.util.Objects;

/** A server-normalized structured claim; no free-text inference is performed. */
public record GroundingClaim(
        GroundingComparisonScope comparisonScope,
        GroundingValueType valueType,
        String normalizationRuleVersion,
        String claimKey,
        String normalizedValue,
        String fingerprint
) {

    public GroundingClaim {
        comparisonScope = Objects.requireNonNull(comparisonScope, "comparisonScope");
        valueType = Objects.requireNonNull(valueType, "valueType");
        normalizationRuleVersion = requireText(
                normalizationRuleVersion,
                "normalizationRuleVersion",
                64
        ).toLowerCase(Locale.ROOT);
        claimKey = requireText(claimKey, "claimKey", 240);
        normalizedValue = requireText(normalizedValue, "normalizedValue", 2000);
        fingerprint = requireText(fingerprint, "fingerprint", 64).toLowerCase(Locale.ROOT);
        if (!fingerprint.matches("^[0-9a-f]{64}$")) {
            throw new IllegalArgumentException("fingerprint must be a SHA-256 hash");
        }
        if (!normalizationRuleVersion.equals(GroundingClaimNormalizer.CURRENT_RULE_VERSION)
                || !claimKey.equals(GroundingClaimNormalizer.canonicalText(claimKey))
                || !normalizedValue.equals(GroundingClaimNormalizer.canonicalValue(
                        valueType,
                        normalizedValue
                ))
                || !fingerprint.equals(GroundingClaimNormalizer.expectedFingerprint(
                        comparisonScope,
                        valueType,
                        normalizationRuleVersion,
                        claimKey,
                        normalizedValue
                ))) {
            throw new IllegalArgumentException("claim must use the current server normalization rule");
        }
    }

    public static GroundingClaim normalize(
            GroundingComparisonScope comparisonScope,
            GroundingValueType valueType,
            String claimKey,
            String rawValue
    ) {
        return GroundingClaimNormalizer.normalize(
                comparisonScope,
                valueType,
                claimKey,
                rawValue
        );
    }

    static GroundingClaim canonical(
            GroundingComparisonScope comparisonScope,
            GroundingValueType valueType,
            String normalizationRuleVersion,
            String claimKey,
            String normalizedValue,
            String fingerprint
    ) {
        return new GroundingClaim(
                comparisonScope,
                valueType,
                normalizationRuleVersion,
                claimKey,
                normalizedValue,
                fingerprint
        );
    }

    private static String requireText(String value, String name, int maxLength) {
        String text = Objects.requireNonNull(value, name).trim();
        if (text.isEmpty() || text.length() > maxLength) {
            throw new IllegalArgumentException(name + " must contain 1.." + maxLength + " characters");
        }
        return text;
    }
}
