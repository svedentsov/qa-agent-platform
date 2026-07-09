package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.schedule.dto.UpdateScheduledJobRequest;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.RetryStrategy;
import com.svedentsov.qa.schedule.model.ScheduleMappingLevel;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import com.svedentsov.qa.schedule.model.ScheduledExecutionMode;
import com.svedentsov.qa.schedule.service.ScheduleService;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Описывает вложенный компонент Schedule Scheduled Job Command Executor, используемый в контуре детерминированных команд agent runtime.
 */
@Component
public class ScheduleScheduledJobCommandExecutor implements DeterministicCommandExecutor {

    private final ScheduleService scheduleService;

    public ScheduleScheduledJobCommandExecutor(ScheduleService scheduleService) {
        this.scheduleService = scheduleService;
    }

    @Override
    public boolean supports(DeterministicCommandExtraction command) {
        return command != null
                && command.domain() == DeterministicCommandDomain.SCHEDULE
                && "scheduledJob".equals(command.targetType())
                && (command.intent() == DeterministicCommandIntent.UPDATE_FIELD
                || command.intent() == DeterministicCommandIntent.DISABLE
                || command.intent() == DeterministicCommandIntent.DELETE);
    }

    @Override
    public DeterministicCommandValidationResult validate(DeterministicCommandExecutionRequest request) {
        DeterministicCommandExtraction command = request.command();
        if (!MultilingualCommandText.hasText(command.targetId())) {
            return DeterministicCommandValidationResult.invalid("Scheduled job id is required.");
        }
        if (parseId(command.targetId()) == null) {
            return DeterministicCommandValidationResult.invalid("Scheduled job id must be a number.");
        }
        if (command.intent() == DeterministicCommandIntent.UPDATE_FIELD) {
            Optional<String> field = ScheduledJobCommandFields.canonical(command.field());
            if (field.isEmpty()) {
                return DeterministicCommandValidationResult.invalid("Unsupported scheduled job field: " + command.field() + ".");
            }
            try {
                updateRequest(field.get(), command.value());
            } catch (IllegalArgumentException error) {
                return DeterministicCommandValidationResult.invalid(error.getMessage());
            }
        }
        return DeterministicCommandValidationResult.ok();
    }

    @Override
    public Mono<DeterministicCommandExecutionResult> execute(DeterministicCommandExecutionRequest request) {
        DeterministicCommandExtraction command = request.command();
        Long id = parseId(command.targetId());
        if (command.intent() == DeterministicCommandIntent.UPDATE_FIELD) {
            return updateField(id, command);
        }
        if (command.intent() == DeterministicCommandIntent.DISABLE) {
            return disable(id, command);
        }
        if (command.intent() == DeterministicCommandIntent.DELETE) {
            return delete(id, command);
        }
        return Mono.just(DeterministicCommandExecutionResult.unsupported(
                "Unsupported scheduled job command: " + command.intent() + "."
        ));
    }

    private Mono<DeterministicCommandExecutionResult> updateField(Long id, DeterministicCommandExtraction command) {
        String field = ScheduledJobCommandFields.canonical(command.field()).orElseThrow();
        UpdateScheduledJobRequest updateRequest = updateRequest(field, command.value());
        return scheduleService.findJobById(id)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Scheduled job not found: " + id)))
                .flatMap(existing -> {
                    Object oldValue = fieldValue(existing, field);
                    return scheduleService.updateJob(id, updateRequest)
                            .map(updated -> DeterministicCommandExecutionResult.executed(
                                    oldValue,
                                    fieldValue(updated, field),
                                    details(command, id, field, "update")
                            ));
                });
    }

    private Mono<DeterministicCommandExecutionResult> disable(Long id, DeterministicCommandExtraction command) {
        return scheduleService.findJobById(id)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Scheduled job not found: " + id)))
                .flatMap(existing -> scheduleService.disableJob(id)
                        .map(updated -> DeterministicCommandExecutionResult.executed(
                                existing.isEnabled(),
                                updated.isEnabled(),
                                details(command, id, ScheduledJobCommandFields.ENABLED, "disable")
                        )));
    }

    private Mono<DeterministicCommandExecutionResult> delete(Long id, DeterministicCommandExtraction command) {
        return scheduleService.findJobById(id)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Scheduled job not found: " + id)))
                .flatMap(existing -> scheduleService.deleteJob(id)
                        .thenReturn(DeterministicCommandExecutionResult.executed(
                                jobSnapshot(existing),
                                null,
                                details(command, id, "", "delete")
                        )));
    }

    private UpdateScheduledJobRequest updateRequest(String field, String value) {
        UpdateRequestBuilder builder = new UpdateRequestBuilder();
        switch (field) {
            case ScheduledJobCommandFields.NAME -> builder.name = requireText(value, field);
            case ScheduledJobCommandFields.DESCRIPTION -> builder.description = value == null ? "" : value.trim();
            case ScheduledJobCommandFields.TRIGGER_TYPE -> builder.triggerType = triggerType(value);
            case ScheduledJobCommandFields.CRON_EXPRESSION -> builder.cronExpression = requireText(value, field);
            case ScheduledJobCommandFields.INTERVAL_MS -> builder.intervalMs = longValue(value, field);
            case ScheduledJobCommandFields.EXECUTE_AT -> builder.executeAt = requireText(value, field);
            case ScheduledJobCommandFields.TIME_ZONE -> builder.timeZone = requireText(value, field);
            case ScheduledJobCommandFields.HANDLER_CLASS -> builder.handlerClass = requireText(value, field);
            case ScheduledJobCommandFields.PARAMETERS -> builder.parameters = value == null ? "" : value.trim();
            case ScheduledJobCommandFields.EXECUTION_MODE -> builder.executionMode = enumValue(ScheduledExecutionMode.class, value, field);
            case ScheduledJobCommandFields.DETERMINISTIC_HANDLER_CLASS -> builder.deterministicHandlerClass = value == null ? "" : value.trim();
            case ScheduledJobCommandFields.DETERMINISTIC_PARAMETERS -> builder.deterministicParameters = value == null ? "" : value.trim();
            case ScheduledJobCommandFields.GATE_HANDLER_CLASS -> builder.gateHandlerClass = value == null ? "" : value.trim();
            case ScheduledJobCommandFields.GATE_PARAMETERS -> builder.gateParameters = value == null ? "" : value.trim();
            case ScheduledJobCommandFields.MAX_RETRIES -> builder.maxRetries = longValue(value, field);
            case ScheduledJobCommandFields.TIMEOUT_MS -> builder.timeoutMs = longValue(value, field);
            case ScheduledJobCommandFields.ENABLED -> builder.enabled = booleanValue(value, field);
            case ScheduledJobCommandFields.PROJECT_ID -> builder.projectId = requireText(value, field);
            case ScheduledJobCommandFields.PIPELINE_NAME -> builder.pipelineName = requireText(value, field);
            case ScheduledJobCommandFields.TARGET_TYPE -> builder.targetType = enumValue(ScheduleTargetType.class, value, field);
            case ScheduledJobCommandFields.TARGET_NAME -> builder.targetName = requireText(value, field);
            case ScheduledJobCommandFields.MAPPING_LEVEL -> builder.mappingLevel = enumValue(ScheduleMappingLevel.class, value, field);
            case ScheduledJobCommandFields.OWNER -> builder.owner = requireText(value, field);
            case ScheduledJobCommandFields.PARAMETER_SCHEMA_ID -> builder.parameterSchemaId = requireText(value, field);
            case ScheduledJobCommandFields.RETRY_STRATEGY -> builder.retryStrategy = enumValue(RetryStrategy.class, value, field);
            case ScheduledJobCommandFields.RETRY_INITIAL_DELAY_MS -> builder.retryInitialDelayMs = longValue(value, field);
            case ScheduledJobCommandFields.RETRY_MULTIPLIER -> builder.retryMultiplier = doubleValue(value, field);
            case ScheduledJobCommandFields.RETRY_MAX_DELAY_MS -> builder.retryMaxDelayMs = longValue(value, field);
            case ScheduledJobCommandFields.RETRY_DELAY_SEQUENCE -> builder.retryDelaySequence = requireText(value, field);
            default -> throw new IllegalArgumentException("Unsupported scheduled job field: " + field + ".");
        }
        return builder.toRequest();
    }

    private Object fieldValue(ScheduledJob job, String field) {
        return switch (field) {
            case ScheduledJobCommandFields.NAME -> job.getName();
            case ScheduledJobCommandFields.DESCRIPTION -> job.getDescription();
            case ScheduledJobCommandFields.TRIGGER_TYPE -> job.getTriggerType();
            case ScheduledJobCommandFields.CRON_EXPRESSION -> job.getCronExpression();
            case ScheduledJobCommandFields.INTERVAL_MS -> job.getIntervalMs();
            case ScheduledJobCommandFields.EXECUTE_AT -> job.getExecuteAt();
            case ScheduledJobCommandFields.TIME_ZONE -> job.getTimeZone();
            case ScheduledJobCommandFields.HANDLER_CLASS -> job.getHandlerClass();
            case ScheduledJobCommandFields.PARAMETERS -> job.getParameters();
            case ScheduledJobCommandFields.EXECUTION_MODE -> job.getExecutionMode();
            case ScheduledJobCommandFields.DETERMINISTIC_HANDLER_CLASS -> job.getDeterministicHandlerClass();
            case ScheduledJobCommandFields.DETERMINISTIC_PARAMETERS -> job.getDeterministicParameters();
            case ScheduledJobCommandFields.GATE_HANDLER_CLASS -> job.getGateHandlerClass();
            case ScheduledJobCommandFields.GATE_PARAMETERS -> job.getGateParameters();
            case ScheduledJobCommandFields.MAX_RETRIES -> job.getMaxRetries();
            case ScheduledJobCommandFields.TIMEOUT_MS -> job.getTimeoutMs();
            case ScheduledJobCommandFields.ENABLED -> job.isEnabled();
            case ScheduledJobCommandFields.PROJECT_ID -> job.getProjectId();
            case ScheduledJobCommandFields.PIPELINE_NAME -> job.getPipelineName();
            case ScheduledJobCommandFields.TARGET_TYPE -> job.getTargetType();
            case ScheduledJobCommandFields.TARGET_NAME -> job.getTargetName();
            case ScheduledJobCommandFields.MAPPING_LEVEL -> job.getMappingLevel();
            case ScheduledJobCommandFields.OWNER -> job.getOwner();
            case ScheduledJobCommandFields.PARAMETER_SCHEMA_ID -> job.getParameterSchemaId();
            case ScheduledJobCommandFields.RETRY_STRATEGY -> job.getRetryStrategy();
            case ScheduledJobCommandFields.RETRY_INITIAL_DELAY_MS -> job.getRetryInitialDelayMs();
            case ScheduledJobCommandFields.RETRY_MULTIPLIER -> job.getRetryMultiplier();
            case ScheduledJobCommandFields.RETRY_MAX_DELAY_MS -> job.getRetryMaxDelayMs();
            case ScheduledJobCommandFields.RETRY_DELAY_SEQUENCE -> job.getRetryDelaySequence();
            default -> null;
        };
    }

    private Map<String, Object> details(
            DeterministicCommandExtraction command,
            Long id,
            String field,
            String action
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("domain", command.domain().name());
        details.put("intent", command.intent().name());
        details.put("targetType", command.targetType());
        details.put("scheduledJobId", id);
        details.put("action", action);
        if (MultilingualCommandText.hasText(field)) {
            details.put("field", field);
        }
        return Map.copyOf(details);
    }

    private Map<String, Object> jobSnapshot(ScheduledJob job) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("id", job.getId());
        putIfPresent(snapshot, "name", job.getName());
        putIfPresent(snapshot, "triggerType", job.getTriggerType());
        snapshot.put("enabled", job.isEnabled());
        return Map.copyOf(snapshot);
    }

    private void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    private Long parseId(String value) {
        if (!MultilingualCommandText.hasText(value)) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private String requireText(String value, String field) {
        String cleaned = MultilingualCommandText.stripOuterQuotes(MultilingualCommandText.stripTrailingPoliteSuffix(value));
        if (!MultilingualCommandText.hasText(cleaned)) {
            throw new IllegalArgumentException(field + " value is required.");
        }
        return cleaned;
    }

    private Long longValue(String value, String field) {
        String cleaned = requireText(value, field).replace("_", "");
        try {
            return Long.parseLong(cleaned);
        } catch (NumberFormatException ignored) {
            throw new IllegalArgumentException(field + " value must be a number.");
        }
    }

    private Double doubleValue(String value, String field) {
        String cleaned = requireText(value, field).replace(',', '.');
        try {
            return Double.parseDouble(cleaned);
        } catch (NumberFormatException ignored) {
            throw new IllegalArgumentException(field + " value must be a decimal number.");
        }
    }

    private Boolean booleanValue(String value, String field) {
        String token = enumToken(value);
        return switch (token) {
            case "true", "1", "yes", "y", "on", "enable", "enabled", "active",
                    "да", "включить",
                    "включена", "активна" -> true;
            case "false", "0", "no", "n", "off", "disable", "disabled", "inactive",
                    "нет", "выключить",
                    "отключить",
                    "выключена",
                    "отключена" -> false;
            default -> throw new IllegalArgumentException(field + " value must be boolean.");
        };
    }

    private JobTriggerType triggerType(String value) {
        String token = enumToken(value);
        return switch (token) {
            case "cron", "crontab", "крон" -> JobTriggerType.CRON;
            case "interval", "интервал" -> JobTriggerType.INTERVAL;
            case "one_time", "onetime", "once", "single",
                    "разово",
                    "однократно" -> JobTriggerType.ONE_TIME;
            case "event", "событие" -> JobTriggerType.EVENT;
            default -> enumValue(JobTriggerType.class, value, ScheduledJobCommandFields.TRIGGER_TYPE);
        };
    }

    private <T extends Enum<T>> T enumValue(Class<T> type, String value, String field) {
        String token = enumToken(value).replace('-', '_').replace(' ', '_').toUpperCase(Locale.ROOT);
        try {
            return Enum.valueOf(type, token);
        } catch (IllegalArgumentException ignored) {
            throw new IllegalArgumentException(field + " value is not supported: " + value + ".");
        }
    }

    private String enumToken(String value) {
        return MultilingualCommandText.normalizeEnumToken(requireText(value, "value"))
                .replace('-', '_')
                .replace(' ', '_');
    }

    /**
     * Собирает служебное состояние Update Request Builder для контура детерминированных команд agent runtime.
     */
    private static final class UpdateRequestBuilder {
        private String name;
        private String description;
        private JobTriggerType triggerType;
        private String cronExpression;
        private Long intervalMs;
        private String executeAt;
        private String timeZone;
        private String handlerClass;
        private String parameters;
        private ScheduledExecutionMode executionMode;
        private String deterministicHandlerClass;
        private String deterministicParameters;
        private String gateHandlerClass;
        private String gateParameters;
        private Long maxRetries;
        private Long timeoutMs;
        private Boolean enabled;
        private String projectId;
        private String pipelineName;
        private ScheduleTargetType targetType;
        private String targetName;
        private ScheduleMappingLevel mappingLevel;
        private String owner;
        private String parameterSchemaId;
        private RetryStrategy retryStrategy;
        private Long retryInitialDelayMs;
        private Double retryMultiplier;
        private Long retryMaxDelayMs;
        private String retryDelaySequence;

        private UpdateScheduledJobRequest toRequest() {
            return new UpdateScheduledJobRequest(
                    name,
                    description,
                    triggerType,
                    cronExpression,
                    intervalMs,
                    executeAt,
                    timeZone,
                    handlerClass,
                    parameters,
                    executionMode,
                    deterministicHandlerClass,
                    deterministicParameters,
                    gateHandlerClass,
                    gateParameters,
                    maxRetries,
                    timeoutMs,
                    enabled,
                    projectId,
                    pipelineName,
                    targetType,
                    targetName,
                    mappingLevel,
                    owner,
                    parameterSchemaId,
                    retryStrategy,
                    retryInitialDelayMs,
                    retryMultiplier,
                    retryMaxDelayMs,
                    retryDelaySequence
            );
        }
    }
}
