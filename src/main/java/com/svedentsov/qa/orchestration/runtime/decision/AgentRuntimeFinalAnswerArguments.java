package com.svedentsov.qa.orchestration.runtime.decision;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Типизированные arguments решения {@code FINAL_ANSWER}.
 */
public record AgentRuntimeFinalAnswerArguments(String answer) {

    public AgentRuntimeFinalAnswerArguments {
        answer = Objects.requireNonNull(answer, "Нужно передать итоговый ответ");
    }

    public static AgentRuntimeFinalAnswerArguments fromAnswer(String answer) {
        return new AgentRuntimeFinalAnswerArguments(answer);
    }

    public static String answerFrom(AgentRuntimeDecision decision) {
        Object answer = AgentRuntimeDecisionArgumentsSnapshot.from(decision).value("answer");
        return AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(answer);
    }

    public static String answerOrEmptyFrom(AgentRuntimeDecision decision) {
        String answer = answerFrom(decision);
        return answer == null ? "" : answer;
    }

    public Map<String, Object> toMap() {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("answer", answer);
        return AgentRuntimeImmutableMaps.copyNullableValues(arguments);
    }
}
