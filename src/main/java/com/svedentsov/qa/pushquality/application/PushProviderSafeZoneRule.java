package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ProviderLimitProfile;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.PushDeterministicRule;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleContext;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushUnicodeTextMetrics;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public final class PushProviderSafeZoneRule implements PushDeterministicRule {

    public static final String CODE = "PROVIDER_SAFE_ZONE_EXCEEDED";
    public static final String VERSION = "provider-safe-zone-rule-v1";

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
        return 220;
    }

    @Override
    public List<RuleFinding> evaluate(RuleContext context) {
        ProviderLimitProfile limits = context.providerLimits();
        int title = PushUnicodeTextMetrics.measure(context.content().title()).graphemes();
        int description = PushUnicodeTextMetrics.measure(
                context.content().description()
        ).graphemes();
        List<Map<String, Object>> diagnostics = new ArrayList<>();
        Set<ContentField> affected = new LinkedHashSet<>();
        exceed(
                "TITLE_GRAPHEME_SAFE_ZONE",
                title,
                limits.titleGraphemeSafeMax(),
                ContentField.TITLE,
                diagnostics,
                affected
        );
        exceed(
                "DESCRIPTION_GRAPHEME_SAFE_ZONE",
                description,
                limits.descriptionGraphemeSafeMax(),
                ContentField.DESCRIPTION,
                diagnostics,
                affected
        );
        if (diagnostics.isEmpty()) {
            return List.of();
        }
        return List.of(new RuleFinding(
                CODE,
                VERSION,
                Severity.MEDIUM,
                false,
                false,
                affected.stream()
                        .map(field -> PushProviderHardLimitRule.evidence(context, field))
                        .toList(),
                "SHORTEN_TO_PROVIDER_LIMIT",
                Map.of(
                        "providerFamily", limits.providerFamily(),
                        "providerProfileVersion", limits.profileVersion(),
                        "diagnostics", List.copyOf(diagnostics)
                )
        ));
    }

    private static void exceed(
            String metric,
            int actual,
            Integer limit,
            ContentField field,
            List<Map<String, Object>> diagnostics,
            Set<ContentField> affected
    ) {
        if (limit != null && actual > limit) {
            diagnostics.add(Map.of(
                    "metric", metric,
                    "actual", actual,
                    "limit", limit
            ));
            affected.add(field);
        }
    }
}
