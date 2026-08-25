package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleContext;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushUnicodeAndProviderRulesTest {

    @Test
    void unicodeRuleFlagsControlsAndBidiButAllowsEmojiJoinersAndLineBreaks() {
        var rule = new PushUnicodeIntegrityRule();

        assertThat(rule.evaluate(context(
                "👨‍👩‍👧‍👦",
                "line one\nline two"
        ))).isEmpty();

        var finding = rule.evaluate(context(
                "a\u200Bb",
                "safe\u202Etext\u0001"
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
                "description"
        )).getFirst();

        assertThat(finding.severity()).isEqualTo(Severity.CRITICAL);
        assertThat(finding.hardGate()).isTrue();
    }

    private RuleContext context(
            String title,
            String description
    ) {
        return new RuleContext(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                "a".repeat(64),
                new NormalizedContent(title, description)
        );
    }
}
