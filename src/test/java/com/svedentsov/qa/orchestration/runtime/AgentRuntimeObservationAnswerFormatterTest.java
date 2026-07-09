package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeObservationAnswerFormatterTest {

    @Test
    void usesPlannerVisibleContentForSessionSearchAnswer() {
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "SESSION_SEARCH",
                AgentRuntimeObservation.Status.SUCCESS,
                "summary",
                Map.of(),
                "tool",
                "SESSION_SEARCH",
                "message content",
                "planner content"
        );

        AgentRuntimeDecision decision = AgentRuntimeObservationAnswerFormatter.explicitSessionSearchAnswer(observation);

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
        assertThat(decision.arguments()).containsEntry("answer", "Результат поиска по сессии:\nplanner content");
    }

    @Test
    void usesUserVisibleContentForSkillViewAnswer() {
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "SKILL_VIEW",
                AgentRuntimeObservation.Status.SUCCESS,
                "summary",
                Map.of(),
                "tool",
                "SKILL_VIEW",
                "message content",
                "planner content"
        );

        AgentRuntimeDecision decision = AgentRuntimeObservationAnswerFormatter.explicitSkillViewAnswer(observation);

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
        assertThat(decision.arguments()).containsEntry("answer", "Результат просмотра навыка:\nmessage content");
    }

    @Test
    void formatsGenericObservationAsFinalAnswer() {
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "root-cause-analyzer",
                AgentRuntimeObservation.Status.SUCCESS,
                "summary",
                Map.of()
        );

        AgentRuntimeDecision decision = AgentRuntimeObservationAnswerFormatter.finalAnswer(observation);

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
        assertThat(decision.arguments()).containsEntry("answer", "summary");
    }
}
