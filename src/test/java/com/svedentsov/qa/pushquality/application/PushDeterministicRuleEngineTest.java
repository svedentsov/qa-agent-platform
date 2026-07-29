package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.PushDeterministicRule;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleContext;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushDeterministicRuleEngineTest {

    @Test
    void evaluatesInStableOrderAndPreservesVersionedProvenance() {
        var engine = new PushDeterministicRuleEngine(List.of(
                rule("SECOND_RULE", "second-v1", 20),
                rule("FIRST_RULE", "first-v2", 10)
        ));

        assertThat(engine.ruleSetVersion())
                .isEqualTo("push-deterministic-rules-v1");
        assertThat(engine.evaluate(context()))
                .extracting(RuleFinding::ruleCode)
                .containsExactly("FIRST_RULE", "SECOND_RULE");
    }

    @Test
    void rejectsDuplicateCodesAndFindingProvenanceMismatch() {
        assertThatThrownBy(() -> new PushDeterministicRuleEngine(List.of(
                rule("DUPLICATE_RULE", "v1", 1),
                rule("DUPLICATE_RULE", "v2", 2)
        ))).isInstanceOf(IllegalStateException.class);

        PushDeterministicRule mismatched = new PushDeterministicRule() {
            @Override
            public String code() {
                return "DECLARED_RULE";
            }

            @Override
            public String version() {
                return "v1";
            }

            @Override
            public int order() {
                return 1;
            }

            @Override
            public List<RuleFinding> evaluate(RuleContext context) {
                return List.of(finding("OTHER_RULE", "v1"));
            }
        };
        var engine = new PushDeterministicRuleEngine(List.of(mismatched));
        assertThatThrownBy(() -> engine.evaluate(context()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsUnapprovedRemediationActionBeforePersistence() {
        PushDeterministicRule rule = new PushDeterministicRule() {
            @Override
            public String code() {
                return "DECLARED_RULE";
            }

            @Override
            public String version() {
                return "v1";
            }

            @Override
            public int order() {
                return 1;
            }

            @Override
            public List<RuleFinding> evaluate(RuleContext context) {
                return List.of(new RuleFinding(
                        code(),
                        version(),
                        Severity.MEDIUM,
                        false,
                        false,
                        List.of(),
                        "MODEL_AUTHORED_REWRITE",
                        Map.of()
                ));
            }
        };

        var engine = new PushDeterministicRuleEngine(List.of(rule));
        assertThatThrownBy(() -> engine.evaluate(context()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("unapproved remediation");
    }

    private PushDeterministicRule rule(String code, String version, int order) {
        return new PushDeterministicRule() {
            @Override
            public String code() {
                return code;
            }

            @Override
            public String version() {
                return version;
            }

            @Override
            public int order() {
                return order;
            }

            @Override
            public List<RuleFinding> evaluate(RuleContext context) {
                return List.of(finding(code, version));
            }
        };
    }

    private RuleFinding finding(String code, String version) {
        return new RuleFinding(
                code,
                version,
                Severity.LOW,
                false,
                false,
                List.of(),
                null,
                Map.of()
        );
    }

    private RuleContext context() {
        return new RuleContext(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                "a".repeat(64),
                new NormalizedContent("Title", "Description")
        );
    }
}
