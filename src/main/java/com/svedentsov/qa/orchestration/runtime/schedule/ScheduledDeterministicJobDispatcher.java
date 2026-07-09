package com.svedentsov.qa.orchestration.runtime.schedule;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobExecutionResult;
import com.svedentsov.qa.schedule.model.JobHandler;
import com.svedentsov.qa.schedule.model.JobHandlerRegistry;
import com.svedentsov.qa.schedule.model.ResultProducingJobHandler;
import com.svedentsov.qa.schedule.model.ScheduledExecutionMode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Описывает вложенный компонент Scheduled Deterministic Job Dispatcher, используемый в контуре планировщика agent runtime.
 */
final class ScheduledDeterministicJobDispatcher {

    private static final List<String> CONTROL_KEYS = List.of(
            "executionMode",
            "noAgent",
            "gatedAgent",
            "deterministicHandlerClass",
            "noAgentHandlerClass",
            "gateHandlerClass",
            "deterministicParameters",
            "noAgentParameters",
            "handlerParameters",
            "gateParameters"
    );

    private final Supplier<JobHandlerRegistry> jobHandlerRegistrySupplier;
    private final ObjectMapper objectMapper;

    ScheduledDeterministicJobDispatcher(JobHandlerRegistry jobHandlerRegistry, ObjectMapper objectMapper) {
        this(() -> jobHandlerRegistry, objectMapper);
    }

    ScheduledDeterministicJobDispatcher(Supplier<JobHandlerRegistry> jobHandlerRegistrySupplier, ObjectMapper objectMapper) {
        this.jobHandlerRegistrySupplier = jobHandlerRegistrySupplier;
        this.objectMapper = objectMapper;
    }

    JobExecutionResult execute(
            ScheduledJob source,
            String handlerClass,
            Map<String, Object> sourceParameters,
            ScheduledExecutionMode mode
    ) throws Exception {
        if (handlerClass == null || handlerClass.isBlank()) {
            throw new ScheduledExecutionModeException(
                    "Deterministic handler class is required.",
                    missingFailureType(mode)
            );
        }
        if (source != null && handlerClass.trim().equals(source.getHandlerClass())) {
            throw new ScheduledExecutionModeException(
                    "Scheduled agent runtime cannot delegate deterministic work to itself.",
                    ScheduledAgentRuntimeFailureTypes.SCHEDULED_HANDLER_FORBIDDEN
            );
        }
        JobHandler handler = jobHandlerRegistrySupplier.get().findHandler(handlerClass)
                .orElseThrow(() -> new ScheduledExecutionModeException(
                        "Deterministic handler is not registered: " + handlerClass,
                        ScheduledAgentRuntimeFailureTypes.SCHEDULED_HANDLER_NOT_REGISTERED
                ));
        if (!(handler instanceof ResultProducingJobHandler resultProducingJobHandler)) {
            throw new ScheduledExecutionModeException(
                    "Deterministic handler must implement ResultProducingJobHandler: " + handlerClass,
                    ScheduledAgentRuntimeFailureTypes.SCHEDULED_HANDLER_FORBIDDEN
            );
        }
        return resultProducingJobHandler.executeWithResult(delegateJob(source, handlerClass, sourceParameters, mode));
    }

    private ScheduledJob delegateJob(
            ScheduledJob source,
            String handlerClass,
            Map<String, Object> sourceParameters,
            ScheduledExecutionMode mode
    ) throws JsonProcessingException {
        ScheduledJob delegate = new ScheduledJob();
        if (source != null) {
            delegate.setId(source.getId());
            delegate.setName(source.getName());
            delegate.setDescription(source.getDescription());
            delegate.setTriggerType(source.getTriggerType());
            delegate.setCronExpression(source.getCronExpression());
            delegate.setIntervalMs(source.getIntervalMs());
            delegate.setExecuteAt(source.getExecuteAt());
            delegate.setTimeZone(source.getTimeZone());
            delegate.setTimeoutMs(source.getTimeoutMs());
            delegate.setProjectId(source.getProjectId());
            delegate.setTargetType(source.getTargetType());
            delegate.setTargetName(source.getTargetName());
            delegate.setPipelineName(source.getPipelineName());
            delegate.setOwner(source.getOwner());
            delegate.setMappingLevel(source.getMappingLevel());
            delegate.setEnabled(source.isEnabled());
        }
        delegate.setHandlerClass(handlerClass.trim());
        delegate.setParameters(objectMapper.writeValueAsString(delegateParameters(source, sourceParameters, mode)));
        return delegate;
    }

    private Map<String, Object> delegateParameters(
            ScheduledJob source,
            Map<String, Object> sourceParameters,
            ScheduledExecutionMode mode
    ) throws JsonProcessingException {
        Map<String, Object> firstClassParameters = firstClassParameters(source, mode);
        if (firstClassParameters != null) {
            return firstClassParameters;
        }
        Map<String, Object> payload = sourceParameters == null ? Map.of() : sourceParameters;
        Object nested = switch (mode) {
            case NO_AGENT -> firstPresent(payload, "noAgentParameters", "deterministicParameters", "handlerParameters");
            case GATED_AGENT -> firstPresent(payload, "gateParameters", "handlerParameters");
            case AGENT -> null;
        };
        if (nested instanceof Map<?, ?> map) {
            return AgentRuntimeImmutableMaps.copyNestedStringKeys(map);
        }
        Map<String, Object> copy = new LinkedHashMap<>(AgentRuntimeImmutableMaps.copyNestedNullableValues(payload));
        CONTROL_KEYS.forEach(copy::remove);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(copy);
    }

    private Map<String, Object> firstClassParameters(ScheduledJob source, ScheduledExecutionMode mode) throws JsonProcessingException {
        if (source == null) {
            return null;
        }
        String raw = switch (mode) {
            case NO_AGENT -> source.getDeterministicParameters();
            case GATED_AGENT -> source.getGateParameters();
            case AGENT -> null;
        };
        if (raw == null || raw.isBlank()) {
            return null;
        }
        Object parsed = objectMapper.readValue(raw, Object.class);
        if (parsed instanceof Map<?, ?> map) {
            return AgentRuntimeImmutableMaps.copyNestedStringKeys(map);
        }
        throw new ScheduledExecutionModeException(
                "Deterministic handler parameters must be a JSON object.",
                ScheduledAgentRuntimeFailureTypes.SCHEDULED_HANDLER_PARAMETERS_INVALID
        );
    }

    private Object firstPresent(Map<String, Object> payload, String... keys) {
        for (String key : keys) {
            if (payload.containsKey(key)) {
                return payload.get(key);
            }
        }
        return null;
    }

    private String missingFailureType(ScheduledExecutionMode mode) {
        if (mode == ScheduledExecutionMode.GATED_AGENT) {
            return ScheduledAgentRuntimeFailureTypes.GATED_AGENT_GATE_MISSING;
        }
        return ScheduledAgentRuntimeFailureTypes.SCHEDULED_HANDLER_MISSING;
    }
}
