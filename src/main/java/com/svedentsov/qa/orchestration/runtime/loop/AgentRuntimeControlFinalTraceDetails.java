package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.*;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlCommand;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали финального события трассы после терминальной управляющей команды.
 */
record AgentRuntimeControlFinalTraceDetails(int answerLength, String controlCommand) {

    AgentRuntimeControlFinalTraceDetails {
        controlCommand = controlCommand == null ? null : AgentRuntimeRedactor.redactText(controlCommand);
    }

    static AgentRuntimeControlFinalTraceDetails from(String answer, AgentRuntimeControlCommand command) {
        return new AgentRuntimeControlFinalTraceDetails(
                answer == null ? 0 : answer.length(),
                command.type().name()
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("answerLength", Math.max(0, answerLength));
        details.put("controlCommand", controlCommand);
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }
}
