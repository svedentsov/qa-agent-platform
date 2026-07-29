package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleContext;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushUnresolvedPlaceholderRuleTest {

    private final PushUnresolvedPlaceholderRule rule =
            new PushUnresolvedPlaceholderRule();

    @Test
    void detectsEveryApprovedPlaceholderFamilyAsDeterministicCritical() {
        var findings = rule.evaluate(context(
                "🎁 {{name}}",
                "Скидка ${discount}; %FIRST_NAME%; [object Object]; null; undefined"
        ));

        assertThat(findings).hasSize(1);
        var finding = findings.getFirst();
        assertThat(finding.ruleCode()).isEqualTo("UNRESOLVED_PLACEHOLDER");
        assertThat(finding.ruleVersion()).isEqualTo("placeholder-rule-v1");
        assertThat(finding.severity()).isEqualTo(Severity.CRITICAL);
        assertThat(finding.hardGate()).isTrue();
        assertThat(finding.remediationActionCode()).isEqualTo("REPLACE_PLACEHOLDER");
        assertThat(finding.evidence()).hasSize(6);
        assertThat(finding.evidence().getFirst().field()).isEqualTo(ContentField.TITLE);
        assertThat(finding.evidence().getFirst().startCodePoint()).isEqualTo(2);
        assertThat(finding.evidence().getFirst().endCodePoint()).isEqualTo(10);
        assertThat(finding.evidence())
                .allMatch(evidence -> evidence.excerptHash().matches("[0-9a-f]{64}"));
    }

    @Test
    void isCaseAwareForPercentTokensAndAvoidsWordFragments() {
        assertThat(rule.evaluate(context(
                "Скидка 20%",
                "The nullable field is documented; use %first_name% only in examples"
        ))).isEmpty();
        assertThat(rule.evaluate(context("Undefined", "OK"))).hasSize(1);
    }

    @Test
    void deduplicatesOverlappingDetectorsAndKeepsStableOrdering() {
        var first = rule.evaluate(context("null {{x}}", "[object Object]"));
        var second = rule.evaluate(context("null {{x}}", "[object Object]"));

        assertThat(first).isEqualTo(second);
        assertThat(first.getFirst().evidence())
                .extracting(evidence -> evidence.field().name())
                .containsExactly("TITLE", "TITLE", "DESCRIPTION");
    }

    private RuleContext context(String title, String description) {
        return new RuleContext(
                UUID.fromString("10000000-0000-0000-0000-000000000001"),
                UUID.fromString("10000000-0000-0000-0000-000000000002"),
                UUID.fromString("10000000-0000-0000-0000-000000000003"),
                UUID.fromString("10000000-0000-0000-0000-000000000004"),
                1,
                "a".repeat(64),
                new NormalizedContent(title, description)
        );
    }
}
