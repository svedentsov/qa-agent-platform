package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorAttemptResultContracts.*;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

class PushEvaluatorAttemptResultContractsTest {
    @Test void numericProjectionKeepsZeroAndBoundedEvidenceWithoutPrivateIdentityOrFinalVerdict() {
        var value=new ConfigurableEvaluatorScoreResult("row:2","a".repeat(64),
            EvaluatorRuleCode.of("CHECK_A",EvaluatorRuleGroup.GENERAL),BigDecimal.ZERO,"Saved reason",
            List.of(new EvaluatorScoreEvidence(SemanticContentField.TITLE,"Quote",2)));
        var safe=AttemptResultValues.from(value);
        assertThat(safe.rawScore()).isEqualByComparingTo("0");
        assertThat(safe.evidence().getFirst().occurrence()).isEqualTo(2);
        assertThat(new JsonMapper().valueToTree(safe).toString()).doesNotContain("contentHash","itemRef","ruleCode","applicability","verdict");
    }

    @Test void categoricalProjectionKeepsAbstainAndCoordinatesWithoutInventingScore() {
        var code=EvaluatorRuleCode.of("CHECK_A",EvaluatorRuleGroup.GENERAL);
        var abstain=AttemptResultValues.from(new ConfigurableEvaluatorResult("row:2","a".repeat(64),code,
            EvaluatorOutcome.ABSTAIN,null,null,null,AbstainReason.AMBIGUOUS_INPUT));
        assertThat(abstain.rawScore()).isNull();
        assertThat(abstain.outcome()).isEqualTo(EvaluatorOutcome.ABSTAIN);
        var negative=AttemptResultValues.from(new ConfigurableEvaluatorResult("row:2","a".repeat(64),code,
            EvaluatorOutcome.VIOLATION,EvaluatorReasonCode.RULE_VIOLATION_OBSERVED,
            new EvidenceSpan(SemanticContentField.TITLE,2,7,"Quote"),EvaluatorRationaleCode.DIRECT_RULE_EVIDENCE,null));
        assertThat(negative.evidence().getFirst().startCodePoint()).isEqualTo(2);
        assertThat(negative.evidence().getFirst().occurrence()).isNull();
    }

    @Test void refusesMixedSchemasBadScalesAndUnboundEvidence() {
        assertThatThrownBy(()->new AttemptResultValues("unknown",null,null,null,null,null,null,List.of()))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new AttemptResultValues("configurable-evaluator-score-v2",BigDecimal.TEN,"Reason",null,null,null,null,List.of()))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new AttemptResultValues("configurable-evaluator-v1",BigDecimal.ZERO,null,EvaluatorOutcome.COMPLIANT,
            EvaluatorReasonCode.RULE_COMPLIANT,null,null,List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new AttemptResultEvidence(SemanticContentField.TITLE,"Quote",1,0,5))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new AttemptResultEvidence(SemanticContentField.TITLE,"Quote",null,3,3))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new AttemptResultValues("configurable-evaluator-v1",null,null,EvaluatorOutcome.VIOLATION,
            EvaluatorReasonCode.RULE_COMPLIANT,null,null,List.of())).isInstanceOf(IllegalArgumentException.class);
    }
}
