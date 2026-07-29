package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ProviderLimitProfile;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RecipientLeakProbe;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleContext;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushRecipientIdLeakageRuleTest {

    private static final String RAW_ID = "customer-secret-42";
    private final PushRecipientIdLeakageRule rule = new PushRecipientIdLeakageRule();

    @Test
    void exactRecipientLiteralCreatesCriticalHashedEvidenceOnly() {
        RuleContext context = context(
                "🎁 " + RAW_ID,
                "Повтор: " + RAW_ID,
                new RecipientLeakProbe(RAW_ID)
        );

        var finding = rule.evaluate(context).getFirst();

        assertThat(finding.ruleCode()).isEqualTo("RECIPIENT_ID_EXPOSED");
        assertThat(finding.severity()).isEqualTo(Severity.CRITICAL);
        assertThat(finding.hardGate()).isTrue();
        assertThat(finding.remediationActionCode())
                .isEqualTo("REMOVE_RECIPIENT_IDENTIFIER");
        assertThat(finding.evidence()).hasSize(2);
        assertThat(finding.evidence().getFirst().startCodePoint()).isEqualTo(2);
        assertThat(finding.toString()).doesNotContain(RAW_ID);
        assertThat(context.toString()).doesNotContain(RAW_ID);
        assertThat(context.recipientLeakProbe().toString()).isEqualTo(
                "[REDACTED_RECIPIENT_ID]"
        );
    }

    @Test
    void comparisonIsExactAndAbsentProbeCannotGuessFromHmac() {
        assertThat(rule.evaluate(context(
                "CUSTOMER-SECRET-42",
                "customer-secret",
                new RecipientLeakProbe(RAW_ID)
        ))).isEmpty();
        assertThat(rule.evaluate(context("safe", "safe", null))).isEmpty();
    }

    private RuleContext context(
            String title,
            String description,
            RecipientLeakProbe probe
    ) {
        return new RuleContext(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                "a".repeat(64),
                new NormalizedContent(title, description),
                ProviderLimitProfile.unbounded(),
                probe
        );
    }
}
