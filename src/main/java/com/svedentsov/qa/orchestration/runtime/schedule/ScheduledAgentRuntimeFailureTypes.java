package com.svedentsov.qa.orchestration.runtime.schedule;

/**
 * Описывает вложенный компонент Scheduled Agent Runtime Failure Types, используемый в контуре планировщика agent runtime.
 */
final class ScheduledAgentRuntimeFailureTypes {

    static final String SCHEDULED_EXECUTION_MODE_INVALID = "SCHEDULED_EXECUTION_MODE_INVALID";
    static final String SCHEDULED_EXECUTION_MODE_CONFLICT = "SCHEDULED_EXECUTION_MODE_CONFLICT";
    static final String SCHEDULED_HANDLER_MISSING = "SCHEDULED_HANDLER_MISSING";
    static final String SCHEDULED_HANDLER_NOT_REGISTERED = "SCHEDULED_HANDLER_NOT_REGISTERED";
    static final String SCHEDULED_HANDLER_FORBIDDEN = "SCHEDULED_HANDLER_FORBIDDEN";
    static final String SCHEDULED_HANDLER_PARAMETERS_INVALID = "SCHEDULED_HANDLER_PARAMETERS_INVALID";
    static final String NO_AGENT_HANDLER_FAILED = "NO_AGENT_HANDLER_FAILED";
    static final String NO_AGENT_HANDLER_EXCEPTION = "NO_AGENT_HANDLER_EXCEPTION";
    static final String GATED_AGENT_GATE_MISSING = "GATED_AGENT_GATE_MISSING";
    static final String GATED_AGENT_GATE_FAILED = "GATED_AGENT_GATE_FAILED";
    static final String GATED_AGENT_GATE_EXCEPTION = "GATED_AGENT_GATE_EXCEPTION";
    static final String GATED_AGENT_INVALID_GATE_RESULT = "GATED_AGENT_INVALID_GATE_RESULT";
    static final String GATED_AGENT_FORBIDDEN_OVERRIDE = "GATED_AGENT_FORBIDDEN_OVERRIDE";
    static final String GATED_AGENT_UNSAFE_CONTEXT = "GATED_AGENT_UNSAFE_CONTEXT";

    private ScheduledAgentRuntimeFailureTypes() {
    }
}
