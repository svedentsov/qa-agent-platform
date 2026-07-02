package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Типизированные arguments решения {@code FINAL_ANSWER}.
 */
record AgentRuntimeFinalAnswerArguments(String answer) {

    AgentRuntimeFinalAnswerArguments {
        answer = Objects.requireNonNull(answer, "Нужно передать итоговый ответ");
    }

    static AgentRuntimeFinalAnswerArguments fromAnswer(String answer) {
        return new AgentRuntimeFinalAnswerArguments(answer);
    }

    static String answerFrom(AgentRuntimeDecision decision) {
        Object answer = AgentRuntimeDecisionArgumentsSnapshot.from(decision).value("answer");
        return AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(answer);
    }

    static String answerOrEmptyFrom(AgentRuntimeDecision decision) {
        String answer = answerFrom(decision);
        return answer == null ? "" : answer;
    }

    Map<String, Object> toMap() {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("answer", answer);
        return AgentRuntimeImmutableMaps.copyNullableValues(arguments);
    }
}
