package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.PushDeterministicRule;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleContext;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationAction;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Immutable deterministic ordering and version boundary for all automatic MVP rules.
 */
@Service
public final class PushDeterministicRuleEngine {

    public static final String RULE_SET_VERSION = "push-deterministic-rules-v1";

    private final List<PushDeterministicRule> rules;

    public PushDeterministicRuleEngine(List<PushDeterministicRule> rules) {
        List<PushDeterministicRule> ordered = rules.stream()
                .sorted(Comparator
                        .comparingInt(PushDeterministicRule::order)
                        .thenComparing(PushDeterministicRule::code)
                        .thenComparing(PushDeterministicRule::version))
                .toList();
        Set<String> codes = new HashSet<>();
        for (PushDeterministicRule rule : ordered) {
            if (rule.order() < 0
                    || rule.code() == null
                    || !rule.code().matches("[A-Z][A-Z0-9_]{1,79}")
                    || rule.version() == null
                    || rule.version().isBlank()
                    || rule.version().length() > 80) {
                throw new IllegalStateException("Invalid deterministic Push Quality rule");
            }
            if (!codes.add(rule.code())) {
                throw new IllegalStateException(
                        "Duplicate deterministic Push Quality rule code: " + rule.code()
                );
            }
        }
        this.rules = List.copyOf(ordered);
    }

    public String ruleSetVersion() {
        return RULE_SET_VERSION;
    }

    public List<RuleFinding> evaluate(RuleContext context) {
        List<RuleFinding> findings = new ArrayList<>();
        for (PushDeterministicRule rule : rules) {
            List<RuleFinding> result = rule.evaluate(context);
            if (result == null) {
                throw new IllegalStateException(
                        "Deterministic rule returned null: " + rule.code()
                );
            }
            for (RuleFinding finding : result) {
                if (!rule.code().equals(finding.ruleCode())
                        || !rule.version().equals(finding.ruleVersion())) {
                    throw new IllegalStateException(
                            "Deterministic finding provenance mismatch for " + rule.code()
                    );
                }
                requireApprovedRemediation(finding);
                findings.add(finding);
            }
        }
        return List.copyOf(findings);
    }

    private static void requireApprovedRemediation(RuleFinding finding) {
        if (finding.remediationActionCode() == null) {
            return;
        }
        try {
            RemediationAction.valueOf(finding.remediationActionCode());
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "Deterministic finding uses an unapproved remediation "
                            + "action",
                    exception
            );
        }
    }
}
