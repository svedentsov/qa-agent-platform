package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ProviderLimitProfile;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleContext;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushUnicodeAndProviderRulesTest {

    @Test
    void confirmedProviderHardLimitsCreateCriticalButNullLimitsDoNot() {
        var rule = new PushProviderHardLimitRule();
        ProviderLimitProfile limits = new ProviderLimitProfile(
                "FCM",
                "fcm-test-v1",
                1,
                20,
                null,
                null,
                30,
                null,
                null,
                4
        );

        var finding = rule.evaluate(context("👨‍👩‍👧‍👦A", "description", limits))
                .getFirst();

        assertThat(finding.severity()).isEqualTo(Severity.CRITICAL);
        assertThat(finding.hardGate()).isTrue();
        assertThat(finding.ruleCode()).isEqualTo("PROVIDER_HARD_LIMIT_EXCEEDED");
        assertThat(finding.remediationActionCode()).isEqualTo("SHORTEN_TO_PROVIDER_LIMIT");
        assertThat(finding.details().get("violations").toString())
                .contains("TITLE_GRAPHEMES")
                .contains("PAYLOAD_UTF8_BYTES");
        assertThat(rule.evaluate(context(
                "any title",
                "any description",
                ProviderLimitProfile.unbounded()
        ))).isEmpty();
    }

    @Test
    void safeZoneDiagnosticNeverBecomesAHardGate() {
        var rule = new PushProviderSafeZoneRule();
        ProviderLimitProfile limits = new ProviderLimitProfile(
                "APNS",
                "apns-display-v1",
                null,
                null,
                null,
                null,
                null,
                3,
                5,
                0
        );

        var finding = rule.evaluate(context("Four", "123456", limits)).getFirst();

        assertThat(finding.severity()).isEqualTo(Severity.MEDIUM);
        assertThat(finding.hardGate()).isFalse();
        assertThat(finding.requiresHumanReview()).isFalse();
    }

    @Test
    void unicodeRuleFlagsControlsAndBidiButAllowsEmojiJoinersAndLineBreaks() {
        var rule = new PushUnicodeIntegrityRule();

        assertThat(rule.evaluate(context(
                "👨‍👩‍👧‍👦",
                "line one\nline two",
                ProviderLimitProfile.unbounded()
        ))).isEmpty();

        var finding = rule.evaluate(context(
                "a\u200Bb",
                "safe\u202Etext\u0001",
                ProviderLimitProfile.unbounded()
        )).getFirst();
        assertThat(finding.severity()).isEqualTo(Severity.HIGH);
        assertThat(finding.hardGate()).isFalse();
        assertThat(finding.requiresHumanReview()).isTrue();
        assertThat(finding.evidence()).hasSize(3);
    }

    @Test
    void unpairedSurrogateFailsClosedAsInvalidUnicode() {
        var finding = new PushUnicodeIntegrityRule().evaluate(context(
                "\uD800",
                "description",
                ProviderLimitProfile.unbounded()
        )).getFirst();

        assertThat(finding.severity()).isEqualTo(Severity.CRITICAL);
        assertThat(finding.hardGate()).isTrue();
    }

    private RuleContext context(
            String title,
            String description,
            ProviderLimitProfile limits
    ) {
        return new RuleContext(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                "a".repeat(64),
                new NormalizedContent(title, description),
                limits
        );
    }
}
