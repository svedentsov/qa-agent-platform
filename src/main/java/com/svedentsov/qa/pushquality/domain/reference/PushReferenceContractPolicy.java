package com.svedentsov.qa.pushquality.domain.reference;

import com.svedentsov.qa.pushquality.domain.PushReferenceContracts.CampaignObjectiveRule;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts.EligibilityRule;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts.ProductCatalogEntry;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts.ProductOffer;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts.PromotionRule;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Canonical validation policy for immutable reference snapshots. */
public final class PushReferenceContractPolicy {

    private static final Pattern CODE =
            Pattern.compile("^[A-Z][A-Z0-9_]{0,79}$");
    private static final Pattern REFERENCE =
            Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}$");
    private static final Pattern CURRENCY =
            Pattern.compile("^[A-Z]{3}$");
    private static final long MAX_MINOR_AMOUNT = 1_000_000_000_000L;

    private PushReferenceContractPolicy() {
    }

    public static void validateReferences(
            List<PromotionRule> promotions,
            List<ProductCatalogEntry> products,
            List<ProductOffer> offers,
            List<EligibilityRule> eligibility
    ) {
        Set<String> productRefs = products.stream()
                .map(ProductCatalogEntry::productRef)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        Set<String> eligibilityRefs = eligibility.stream()
                .map(EligibilityRule::eligibilityRef)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        for (ProductOffer offer : offers) {
            if (!productRefs.contains(offer.productRef())) {
                throw new IllegalArgumentException(
                        "Offer references an unknown product"
                );
            }
        }
        for (PromotionRule promotion : promotions) {
            if (!productRefs.containsAll(promotion.productRefs())) {
                throw new IllegalArgumentException(
                        "Promotion references an unknown product"
                );
            }
            if (promotion.eligibilityRef() != null
                    && !eligibilityRefs.contains(
                    promotion.eligibilityRef()
            )) {
                throw new IllegalArgumentException(
                        "Promotion references unknown eligibility"
                );
            }
        }
    }

    public static void validateUnambiguousOffers(List<ProductOffer> offers) {
        for (int leftIndex = 0; leftIndex < offers.size(); leftIndex++) {
            ProductOffer left = offers.get(leftIndex);
            for (int rightIndex = leftIndex + 1;
                    rightIndex < offers.size();
                    rightIndex++) {
                ProductOffer right = offers.get(rightIndex);
                if (left.productRef().equals(right.productRef())
                        && windowsOverlap(
                        left.validFrom(),
                        left.validTo(),
                        right.validFrom(),
                        right.validTo()
                )) {
                    throw new IllegalArgumentException(
                            "Product offers must not have overlapping "
                                    + "validity windows"
                    );
                }
            }
        }
    }

    public static void validateCampaignObjectives(
            List<CampaignObjectiveRule> campaignObjectives
    ) {
        Set<String> keys = new HashSet<>();
        for (CampaignObjectiveRule objective : campaignObjectives) {
            String key = objective.campaignType()
                    + '\u0000'
                    + objective.objectiveCode();
            if (!keys.add(key)) {
                throw new IllegalArgumentException(
                        "Campaign type and objective code must be unique"
                );
            }
        }
    }

    public static boolean windowsOverlap(
            Instant leftFrom,
            Instant leftTo,
            Instant rightFrom,
            Instant rightTo
    ) {
        return leftFrom.isBefore(rightTo) && rightFrom.isBefore(leftTo);
    }

    public static <T> List<T> bounded(
            List<T> values,
            int maximum,
            String field
    ) {
        List<T> result = List.copyOf(values == null ? List.of() : values);
        if (result.size() > maximum
                || result.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    field + " exceeds its bounded contract"
            );
        }
        return result;
    }

    public static <T> void unique(
            List<T> values,
            Function<T, String> key,
            String field
    ) {
        Set<String> seen = new HashSet<>();
        if (values.stream().map(key).anyMatch(value -> !seen.add(value))) {
            throw new IllegalArgumentException(
                    field + " references must be unique"
            );
        }
    }

    public static List<String> references(
            List<String> values,
            int maximum,
            String field
    ) {
        List<String> result = boundedStrings(values, maximum, field)
                .stream()
                .map(value -> reference(value, field))
                .toList();
        requireUnique(result, field);
        return result;
    }

    public static List<String> codeList(
            List<String> values,
            int maximum,
            String field
    ) {
        List<String> result = boundedStrings(values, maximum, field)
                .stream()
                .map(value -> code(value, field))
                .toList();
        requireUnique(result, field);
        return result;
    }

    public static List<String> textList(
            List<String> values,
            int maximum,
            int maxLength,
            String field
    ) {
        List<String> result = boundedStrings(values, maximum, field)
                .stream()
                .map(value -> text(value, field, maxLength))
                .toList();
        Set<String> folded = new HashSet<>();
        if (result.stream()
                .map(value -> value.toLowerCase(Locale.ROOT))
                .anyMatch(value -> !folded.add(value))) {
            throw new IllegalArgumentException(
                    field + " must be case-insensitively unique"
            );
        }
        return result;
    }

    public static List<String> boundedStrings(
            List<String> values,
            int maximum,
            String field
    ) {
        List<String> result = List.copyOf(values == null ? List.of() : values);
        if (result.size() > maximum
                || result.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    field + " exceeds its bounded contract"
            );
        }
        return result;
    }

    public static List<String> campaignTypes(List<String> values) {
        List<String> result = codeList(values, 3, "campaignTypes");
        result.forEach(PushReferenceContractPolicy::campaignType);
        return result;
    }

    public static String campaignType(String value) {
        String normalized = code(value, "campaignType");
        if (!Set.of("PROMO", "REACTIVATION", "SERVICE")
                .contains(normalized)) {
            throw new IllegalArgumentException("Unsupported campaignType");
        }
        return normalized;
    }

    public static String code(String value, String field) {
        String normalized = text(value, field, 80)
                .toUpperCase(Locale.ROOT);
        if (!CODE.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    public static String reference(String value, String field) {
        String normalized = text(value, field, 160);
        if (!REFERENCE.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    public static String nullableReference(String value, String field) {
        return value == null ? null : reference(value, field);
    }

    public static String hash(String value, String field) {
        if (value == null || !value.matches("^[0-9a-f]{64}$")) {
            throw new IllegalArgumentException(
                    field + " must be a lowercase SHA-256"
            );
        }
        return value;
    }

    public static String languageTag(String value) {
        String normalized = text(value, "locale", 40);
        if (!normalized.matches(
                "^[A-Za-z]{2,3}(?:-[A-Za-z0-9]{2,8}){0,3}$"
        )) {
            throw new IllegalArgumentException("locale is invalid");
        }
        return normalized;
    }

    public static Long minorAmount(Long value, String field) {
        if (value != null && (value < 0 || value > MAX_MINOR_AMOUNT)) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value;
    }

    public static String moneyCurrency(String value, boolean required) {
        if (value == null) {
            if (required) {
                throw new IllegalArgumentException(
                        "currency is required for a monetary fact"
                );
            }
            return null;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (!CURRENCY.matcher(normalized).matches()) {
            throw new IllegalArgumentException("currency is invalid");
        }
        return normalized;
    }

    public static String nullableText(
            String value,
            String field,
            int maximum
    ) {
        return value == null ? null : text(value, field, maximum);
    }

    public static String text(
            String value,
            String field,
            int maximum
    ) {
        if (value == null) {
            throw new IllegalArgumentException(field + " is required");
        }
        String normalized = value.trim();
        if (normalized.isEmpty()
                || normalized.length() > maximum
                || normalized.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    public static void requireUnique(
            List<String> values,
            String field
    ) {
        if (values.stream().distinct().count() != values.size()) {
            throw new IllegalArgumentException(
                    field + " values must be unique"
            );
        }
    }
}
