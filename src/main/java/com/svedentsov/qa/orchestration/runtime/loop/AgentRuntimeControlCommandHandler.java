package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.*;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlCommand;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlCommandType;
import com.svedentsov.qa.orchestration.runtime.control.AgentRuntimeControlInbox;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Обрабатывает накопленные управляющие команды агентской среды.
 */
@Component
class AgentRuntimeControlCommandHandler {

    private static final String EVENT_OBSERVATION = AgentRuntimeTraceEvent.AGENT_RUNTIME_OBSERVATION;
    private final AgentRuntimeControlInbox controlInbox;
    private final AgentRuntimeLoopTraceSupport traceSupport;

    AgentRuntimeControlCommandHandler(
            AgentRuntimeControlInbox controlInbox,
            AgentRuntimeLoopTraceSupport traceSupport
    ) {
        this.controlInbox = controlInbox;
        this.traceSupport = traceSupport;
    }

    ControlHandlingResult handle(
            AgentRuntimeState state,
            UUID taskId,
            List<Map<String, Object>> trace
    ) {
        List<AgentRuntimeControlCommand> commands = controlInbox.drain(taskId, sessionId(state));
        if (commands.isEmpty()) {
            return new ControlHandlingResult(state, null);
        }

        AgentRuntimeState nextState = state;
        AgentRuntimeCorrelationIds correlationIds = traceSupport.correlation(state);
        for (AgentRuntimeControlCommand command : commands) {
            AgentRuntimeObservation observation = controlObservation(command);
            traceSupport.addTrace(
                    trace,
                    EVENT_OBSERVATION,
                    "Агентский режим применил управляющую команду.",
                    traceSupport.observationDetails(observation),
                    correlationIds == null ? null : correlationIds.withoutToolCallId()
            );
            nextState = new AgentRuntimeState(
                    nextState.request(),
                    nextState.context(),
                    nextState.catalog(),
                    appendObservation(nextState.observations(), observation),
                    nextState.iteration() + 1
            );

            if (isTerminalControlCommand(command.type())) {
                String answer = terminalControlAnswer(command);
                return new ControlHandlingResult(
                        nextState,
                        new TerminalControl(command, answer)
                );
            }
        }
        return new ControlHandlingResult(nextState, null);
    }

    private AgentRuntimeObservation controlObservation(AgentRuntimeControlCommand command) {
        Map<String, Object> details = new AgentRuntimeControlObservationDetails(command).toMap();

        String summary = "Управляющая команда " + command.type().name() + " применена.";
        String safeMessage = summary + " Длина сообщения: " + length(command.message()) + ".";
        String plannerMessage = command.message() == null || command.message().isBlank()
                ? safeMessage
                : summary + " Инструкция пользователя: " + command.message();
        return new AgentRuntimeObservation(
                "RUNTIME_CONTROL",
                AgentRuntimeObservation.Status.SUCCESS,
                summary,
                details,
                "tool",
                "RUNTIME_CONTROL",
                safeMessage,
                plannerMessage
        );
    }

    private boolean isTerminalControlCommand(AgentRuntimeControlCommandType type) {
        return type == AgentRuntimeControlCommandType.CANCEL
                || type == AgentRuntimeControlCommandType.INTERRUPT
                || type == AgentRuntimeControlCommandType.REJECT;
    }

    private String terminalControlAnswer(AgentRuntimeControlCommand command) {
        return switch (command.type()) {
            case REJECT -> "Агентский режим остановлен: ожидавшее действие отклонено.";
            case INTERRUPT -> "Агентский режим прерван до завершения текущего хода.";
            case CANCEL -> "Агентский режим отменен до завершения текущего хода.";
            default -> "Агентский режим остановлен после управляющей команды.";
        };
    }

    private UUID sessionId(AgentRuntimeState state) {
        AgentRuntimeCorrelationIds correlationIds = traceSupport.correlation(state);
        if (correlationIds != null) {
            return correlationIds.sessionId();
        }
        if (state != null && state.context() != null && state.context().sessionId() != null) {
            return state.context().sessionId();
        }
        return state == null || state.request() == null ? null : state.request().sessionId();
    }

    private List<AgentRuntimeObservation> appendObservation(
            List<AgentRuntimeObservation> observations,
            AgentRuntimeObservation observation
    ) {
        List<AgentRuntimeObservation> next = new ArrayList<>(observations == null ? List.of() : observations);
        next.add(observation);
        return next;
    }

    private int length(String value) {
        return value == null ? 0 : value.length();
    }

    /**
     * Хранит компактный набор данных Control Handling Result, передаваемый внутри контура диалогового цикла agent runtime.
     */
    record ControlHandlingResult(
            AgentRuntimeState state,
            TerminalControl terminalControl
    ) {
    }

    record TerminalControl(AgentRuntimeControlCommand command, String answer) {
    }
}
