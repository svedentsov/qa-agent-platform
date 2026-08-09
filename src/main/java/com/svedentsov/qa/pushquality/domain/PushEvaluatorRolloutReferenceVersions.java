package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .ReferenceVersions;

import java.util.Objects;

/** Exact project-reference pins used by the bootstrap policy. */
public final class PushEvaluatorRolloutReferenceVersions {

    public static final String EDITORIAL_LEXICON =
            "editorial-lexicon-unconfigured-rollout-v1";
    public static final String PAIN_WORD_LIST =
            "pain-word-list-unconfigured-rollout-v1";
    public static final String BRAND_DICTIONARY =
            "brand-dictionary-unconfigured-rollout-v1";
    public static final String EMOJI_POLICY =
            "emoji-policy-unconfigured-rollout-v1";
    public static final String HOLIDAY_POLICY =
            "holiday-policy-unconfigured-rollout-v1";
    public static final String COUNTRY_POLICY =
            "country-policy-unconfigured-rollout-v1";
    public static final String LEGAL_REFERENCE =
            "legal-reference-unconfigured-rollout-v1";
    public static final String PRODUCT_CATALOG =
            "product-catalog-unconfigured-rollout-v1";

    private PushEvaluatorRolloutReferenceVersions() {
    }

    public static void requireExactRollout(ReferenceVersions versions) {
        ReferenceVersions actual = Objects.requireNonNull(
                versions,
                "versions"
        );
        if (!EDITORIAL_LEXICON.equals(actual.editorialLexiconVersion())
                || !PAIN_WORD_LIST.equals(actual.painWordListVersion())
                || !BRAND_DICTIONARY.equals(
                        actual.brandDictionaryVersion()
                )
                || !EMOJI_POLICY.equals(actual.emojiPolicyVersion())
                || !HOLIDAY_POLICY.equals(actual.holidayPolicyVersion())
                || !COUNTRY_POLICY.equals(actual.countryPolicyVersion())
                || !LEGAL_REFERENCE.equals(
                        actual.legalReferenceVersion()
                )
                || !PRODUCT_CATALOG.equals(
                        actual.productCatalogSnapshotId()
                )) {
            throw new IllegalArgumentException(
                    "Evaluator rollout reference versions are not exact"
            );
        }
    }
}
