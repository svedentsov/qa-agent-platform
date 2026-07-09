package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeFinalAnswerArguments;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeDecisionTest {

    @Test
    void finalAnswerFactoryUsesTypedArguments() {
        AgentRuntimeDecision decision = AgentRuntimeDecision.finalAnswer("Готово.");

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
        assertThat(decision.target()).isNull();
        assertThat(decision.arguments()).containsEntry("answer", "Готово.");
        Map<String, Object> finalAnswerArguments = AgentRuntimeFinalAnswerArguments.fromAnswer("Готово.").toMap();
        assertThat(finalAnswerArguments)
                .containsEntry("answer", "Готово.");
        assertThatThrownBy(() -> finalAnswerArguments.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void finalAnswerArgumentsReadAnswerFromDecision() {
        AgentRuntimeDecision decision = new AgentRuntimeDecision(
                AgentRuntimeDecisionType.FINAL_ANSWER,
                null,
                Map.of("answer", 42),
                "numeric answer"
        );

        assertThat(AgentRuntimeFinalAnswerArguments.answerFrom(decision)).isEqualTo("42");
        assertThat(AgentRuntimeFinalAnswerArguments.answerFrom(null)).isNull();
        assertThat(AgentRuntimeFinalAnswerArguments.answerOrEmptyFrom(null)).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedArgumentsAndExportsDeepImmutableMap() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "исходный");
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("details", nested);

        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "root-cause-analyzer",
                arguments,
                "nested decision"
        );

        nested.put("status", "измененный");
        Map<String, Object> details = (Map<String, Object>) decision.arguments().get("details");
        assertThat(details).containsEntry("status", "исходный");
        assertThatThrownBy(() -> decision.arguments().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
