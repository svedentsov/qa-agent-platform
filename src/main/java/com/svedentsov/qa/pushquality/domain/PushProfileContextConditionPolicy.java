package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ConfigurableCampaignType;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ContextFieldCode;

import java.util.Locale;
import java.util.Objects;

/** Canonical comparison policy used only by Profile v3 context conditions. */
public final class PushProfileContextConditionPolicy {

    private PushProfileContextConditionPolicy() {
    }

    public static String campaignType(ConfigurableCampaignType value) {
        return canonical(
                ContextFieldCode.CAMPAIGN_TYPE,
                Objects.requireNonNull(value, "value").name()
        );
    }

    public static boolean matches(
            ContextFieldCode field,
            String actual,
            String expected
    ) {
        return canonical(field, actual).equals(canonical(field, expected));
    }

    public static String canonical(
            ContextFieldCode field,
            String value
    ) {
        Objects.requireNonNull(field, "field");
        String normalized = Objects.requireNonNull(value, "value").trim();
        if (field == ContextFieldCode.HAS_DISCOUNT) {
            return normalized.toLowerCase(Locale.ROOT);
        }
        if (field == ContextFieldCode.CAMPAIGN_TYPE) {
            String campaign = normalized.toUpperCase(Locale.ROOT);
            return "WINBACK".equals(campaign) ? "REACTIVATION" : campaign;
        }
        return normalized.toUpperCase(Locale.ROOT);
    }
}
