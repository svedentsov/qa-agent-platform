package com.svedentsov.qa.schedule.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.schedule.ScheduledAgentRuntimeJobHandler;
import com.svedentsov.qa.schedule.dto.CreateScheduledJobRequest;
import com.svedentsov.qa.schedule.dto.CronPreview;
import com.svedentsov.qa.schedule.dto.ExecutionEstimate;
import com.svedentsov.qa.schedule.dto.FieldValidationError;
import com.svedentsov.qa.schedule.dto.ParameterSchemaField;
import com.svedentsov.qa.schedule.dto.ReliabilityPreview;
import com.svedentsov.qa.schedule.dto.ScheduleBindingPreview;
import com.svedentsov.qa.schedule.dto.SchedulePreviewResponse;
import com.svedentsov.qa.schedule.dto.ScheduleWarning;
import com.svedentsov.qa.schedule.dto.ScheduledJobHandlerDescriptor;
import com.svedentsov.qa.schedule.dto.ScheduledRunPreview;
import com.svedentsov.qa.schedule.model.CronExpressionValidator;
import com.svedentsov.qa.schedule.model.JobHandlerRegistry;
import com.svedentsov.qa.schedule.model.JobHandlerValidator;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.ResultProducingJobHandler;
import com.svedentsov.qa.schedule.model.ScheduleDefaults;
import com.svedentsov.qa.schedule.model.ScheduledExecutionMode;
import com.svedentsov.qa.schedule.model.ValidationResult;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class ScheduleValidationService {

    private final ObjectMapper objectMapper;
    private final CronExpressionValidator cronExpressionValidator;
    private final JobHandlerValidator jobHandlerValidator;
    private final ScheduleCalculationService calculationService;
    private final JobHandlerRegistry jobHandlerRegistry;
    private final Clock clock;

    public ScheduleValidationService(ObjectMapper objectMapper,
                                     CronExpressionValidator cronExpressionValidator,
                                     JobHandlerValidator jobHandlerValidator,
                                     ScheduleCalculationService calculationService,
                                     JobHandlerRegistry jobHandlerRegistry,
                                     Clock clock) {
        this.objectMapper = objectMapper;
        this.cronExpressionValidator = cronExpressionValidator;
        this.jobHandlerValidator = jobHandlerValidator;
        this.calculationService = calculationService;
        this.jobHandlerRegistry = jobHandlerRegistry;
        this.clock = clock;
    }

    public SchedulePreviewResponse validateAndPreview(CreateScheduledJobRequest request, int previewCount) {
        return validateAndPreview(request, previewCount, clock.instant());
    }

    public SchedulePreviewResponse validateAndPreview(CreateScheduledJobRequest request, int previewCount, Instant now) {
        List<FieldValidationError> errors = new ArrayList<>();
        List<ScheduleWarning> warnings = new ArrayList<>();
        ZoneId zone = validateTimeZone(request, errors);
        int safePreviewCount = normalizePreviewCount(previewCount);

        validateRequired(request, errors);
        validateTrigger(request, errors, warnings, zone, now);
        validateHandler(request, errors);
        JsonNode parameters = validateParameters(request, errors);
        validateReliability(request, errors, warnings);

        if (parameters != null) {
            validateParameterSchema(request, parameters, errors, warnings);
            collectParameterWarnings(parameters, warnings);
        }
        validateScheduledAgentRuntimeMode(request, parameters, errors, warnings);

        List<ScheduledRunPreview> nextRuns = List.of();
        CronPreview cron = null;
        if (errors.isEmpty() && request.triggerType() != null) {
            try {
                nextRuns = calculationService.preview(request, safePreviewCount, now);
                rejectPastPreviewRuns(nextRuns, now, errors);
                collectTimingWarnings(request, parameters, nextRuns, warnings, zone);
                if (JobTriggerType.CRON.equals(request.triggerType())) {
                    cron = buildCronPreview(request, zone);
                }
            } catch (RuntimeException e) {
                errors.add(new FieldValidationError("triggerType", "preview_failed", e.getMessage()));
            }
        }

        return new SchedulePreviewResponse(
                errors.isEmpty(),
                zone.getId(),
                List.copyOf(errors),
                List.copyOf(warnings),
                nextRuns,
                new ExecutionEstimate(estimateDurationMs(request), effectiveTimeoutMs(request)),
                new ReliabilityPreview(effectiveMaxRetries(request), effectiveTimeoutMs(request), request.enabled()),
                cron,
                ScheduleBindingPreview.empty()
        );
    }

    private ZoneId validateTimeZone(CreateScheduledJobRequest request, List<FieldValidationError> errors) {
        try {
            return calculationService.resolveZone(request.timeZone());
        } catch (DateTimeException | IllegalArgumentException e) {
            errors.add(new FieldValidationError("timeZone", "invalid_timezone", "Неизвестный часовой пояс: " + request.timeZone()));
            return ZoneId.of(ScheduleCalculationService.DEFAULT_TIME_ZONE);
        }
    }

    private void validateRequired(CreateScheduledJobRequest request, List<FieldValidationError> errors) {
        if (request.name() == null || request.name().isBlank()) {
            errors.add(new FieldValidationError("name", "required", "Название не должно быть пустым"));
        }
        if (request.triggerType() == null) {
            errors.add(new FieldValidationError("triggerType", "required", "Тип триггера обязателен"));
        }
        if (request.handlerClass() == null || request.handlerClass().isBlank()) {
            errors.add(new FieldValidationError("handlerClass", "required", "Класс обработчика не должен быть пустым"));
        }
    }

    private void validateTrigger(CreateScheduledJobRequest request,
                                 List<FieldValidationError> errors,
                                 List<ScheduleWarning> warnings,
                                 ZoneId zone,
                                 Instant now) {
        if (request.triggerType() == null) {
            return;
        }

        if (JobTriggerType.CRON.equals(request.triggerType())) {
            ValidationResult cronValidation = cronExpressionValidator.validate(request.cronExpression());
            if (!cronValidation.isValid()) {
                errors.add(new FieldValidationError("cronExpression", "invalid_cron", cronValidation.getErrorMessage()));
            } else {
                warnIfCronIsTooFrequent(request, warnings, now);
            }
        }

        if (JobTriggerType.INTERVAL.equals(request.triggerType())) {
            if (request.intervalMs() == null || request.intervalMs() <= 0) {
                errors.add(new FieldValidationError("intervalMs", "invalid_interval", "Интервал должен быть больше 0 миллисекунд"));
            } else if (request.intervalMs() < 1_000) {
                errors.add(new FieldValidationError("intervalMs", "interval_too_small", "Интервал должен быть не меньше 1000 миллисекунд"));
            } else if (request.intervalMs() < 60_000) {
                warnings.add(new ScheduleWarning(
                        "frequent_schedule",
                        "medium",
                        "Частое расписание",
                        "Частый интервал может увеличить нагрузку на планировщик",
                        "Интервал меньше одной минуты.",
                        "intervalMs=" + request.intervalMs(),
                        "Для регулярных фоновых задач используйте интервал не меньше 60000 мс."
                ));
            }
        }

        if (JobTriggerType.ONE_TIME.equals(request.triggerType())) {
            if (request.executeAt() == null || request.executeAt().isBlank()) {
                errors.add(new FieldValidationError("executeAt", "required", "Метка времени запуска обязательна для одноразовой задачи"));
            } else {
                try {
                    Instant executeAt = calculationService.parseExecuteAt(request.executeAt(), zone);
                    if (executeAt == null || !executeAt.isAfter(now)) {
                        errors.add(new FieldValidationError("executeAt", "date_in_past", "Дата одноразового запуска должна быть в будущем"));
                    }
                } catch (DateTimeParseException e) {
                    errors.add(new FieldValidationError("executeAt", "invalid_datetime", "Метка времени запуска некорректна"));
                }
            }
        }
    }

    private void validateHandler(CreateScheduledJobRequest request, List<FieldValidationError> errors) {
        if (request.handlerClass() == null || request.handlerClass().isBlank()) {
            return;
        }
        ValidationResult handlerValidation = jobHandlerValidator.validate(request.handlerClass());
        if (!handlerValidation.isValid()) {
            errors.add(new FieldValidationError("handlerClass", "invalid_handler", handlerValidation.getErrorMessage()));
        }
    }

    private void warnIfCronIsTooFrequent(CreateScheduledJobRequest request, List<ScheduleWarning> warnings, Instant now) {
        try {
            List<ScheduledRunPreview> runs = calculationService.preview(request, 2, now);
            if (runs.size() == 2) {
                long distanceMs = runs.get(1).scheduledAt().toEpochMilli() - runs.get(0).scheduledAt().toEpochMilli();
                if (distanceMs < 60_000) {
                    warnings.add(new ScheduleWarning(
                            "frequent_schedule",
                            "medium",
                            "Частое расписание",
                            "Частое CRON-расписание может увеличить нагрузку на планировщик",
                            "Первые два CRON-запуска находятся ближе чем на одну минуту.",
                            "distanceMs=" + distanceMs,
                            "Ослабьте CRON-выражение или перенесите объемную работу на более редкое расписание."
                    ));
                }
            }
        } catch (RuntimeException ignored) {
            // Cron parse errors are already reported as validation errors.
        }
    }

    private JsonNode validateParameters(CreateScheduledJobRequest request, List<FieldValidationError> errors) {
        if (request.parameters() == null || request.parameters().isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(request.parameters());
        } catch (JsonProcessingException e) {
            errors.add(new FieldValidationError("parameters", "invalid_json", "Некорректные JSON-параметры: " + e.getOriginalMessage()));
            return null;
        }
    }

    private void validateReliability(CreateScheduledJobRequest request,
                                     List<FieldValidationError> errors,
                                     List<ScheduleWarning> warnings) {
        if (request.maxRetries() != null && request.maxRetries() < 0) {
            errors.add(new FieldValidationError("maxRetries", "invalid_retries", "Максимум повторов должен быть больше или равен 0"));
        }
        if (request.maxRetries() != null && request.maxRetries() > 5) {
            warnings.add(new ScheduleWarning(
                    "high_retry_count",
                    "medium",
                    "Много повторов",
                    "Большое число повторов может увеличить общее время выполнения",
                    "Настроенное число повторов выше рекомендуемого операционного лимита.",
                    "maxRetries=" + request.maxRetries(),
                    "Оставляйте не больше 5 повторов, если обработчик не идемпотентен или дорог в запуске."
            ));
        }
        if (request.timeoutMs() != null && request.timeoutMs() <= 0) {
            errors.add(new FieldValidationError("timeoutMs", "invalid_timeout", "Таймаут должен быть больше 0 миллисекунд"));
        }
        if (request.timeoutMs() != null && request.timeoutMs() > 600_000) {
            warnings.add(new ScheduleWarning(
                    "high_timeout",
                    "medium",
                    "Долгий таймаут",
                    "Долгий таймаут может занять емкость планировщика",
                    "Настроенный таймаут больше десяти минут.",
                    "timeoutMs=" + request.timeoutMs(),
                    "Сократите таймаут или перенесите задачу в выделенный пул воркеров, если ожидается долгий запуск."
            ));
        }
        if (request.retryInitialDelayMs() != null && request.retryInitialDelayMs() <= 0) {
            errors.add(new FieldValidationError("retryInitialDelayMs", "invalid_retry_delay", "Начальная задержка повтора должна быть больше 0 миллисекунд"));
        }
        if (request.retryMultiplier() != null && request.retryMultiplier() < 1.0D) {
            errors.add(new FieldValidationError("retryMultiplier", "invalid_retry_multiplier", "Множитель повторов должен быть больше или равен 1"));
        }
        if (request.retryMaxDelayMs() != null && request.retryMaxDelayMs() <= 0) {
            errors.add(new FieldValidationError("retryMaxDelayMs", "invalid_retry_max_delay", "Максимальная задержка повтора должна быть больше 0 миллисекунд"));
        }
        if (request.retryDelaySequence() != null && !request.retryDelaySequence().isBlank()) {
            validateRetryDelaySequence(request.retryDelaySequence(), errors);
        }
    }

    private void collectParameterWarnings(JsonNode parameters, List<ScheduleWarning> warnings) {
        JsonNode batchSize = parameters.get("batchSize");
        if (batchSize != null && batchSize.canConvertToLong() && batchSize.asLong() > 1_000) {
            warnings.add(new ScheduleWarning(
                    "high_batch_size",
                    "medium",
                    "Большой размер пакета",
                    "Большой размер пакета (batchSize) может увеличить нагрузку на хранилище и сеть",
                    "Переданные параметры запрашивают пакет больше стандартного безопасного диапазона.",
                    "batchSize=" + batchSize.asLong(),
                    "Используйте значение batchSize <= 1000, если у обработчика нет выделенной емкости."
            ));
        }

        JsonNode source = parameters.get("source");
        if (source != null && source.isTextual() && !source.asText().isBlank() && !"internal".equalsIgnoreCase(source.asText())) {
            warnings.add(new ScheduleWarning(
                    "external_source",
                    "low",
                    "Внешний источник",
                    "Задача зависит от внешнего источника: " + source.asText(),
                    "Параметр source не равен internal.",
                    "source=" + source.asText(),
                    "Проверьте учетные данные, сетевой доступ и внешние лимиты перед включением расписания."
            ));
        }
    }

    private int normalizePreviewCount(int previewCount) {
        return Math.min(Math.max(1, previewCount), ScheduleDefaults.MAX_PREVIEW_COUNT);
    }

    private void rejectPastPreviewRuns(List<ScheduledRunPreview> nextRuns,
                                       Instant now,
                                       List<FieldValidationError> errors) {
        boolean hasPastRun = nextRuns.stream().anyMatch(run -> !run.scheduledAt().isAfter(now));
        if (hasPastRun) {
            errors.add(new FieldValidationError(
                    "nextRuns",
                    "preview_in_past",
                    "Предпросмотр расписания должен содержать только будущие выполнения"
            ));
        }
    }

    private CronPreview buildCronPreview(CreateScheduledJobRequest request, ZoneId zone) {
        return new CronPreview(
                request.cronExpression(),
                cronExpressionValidator.normalize(request.cronExpression()),
                cronExpressionValidator.format(request.cronExpression()),
                describeCron(request.cronExpression(), zone)
        );
    }

    private String describeCron(String cronExpression, ZoneId zone) {
        String normalized = cronExpressionValidator.normalize(cronExpression);
        String[] parts = normalized.split(" ");
        String seconds = parts[0];
        String minutes = parts[1];
        String hours = parts[2];
        String dayOfMonth = parts[3];
        String month = parts[4];
        String dayOfWeek = parts[5];

        if ("0".equals(seconds)
                && isNumber(minutes)
                && isNumber(hours)
                && "*".equals(dayOfMonth)
                && "*".equals(month)
                && "*".equals(dayOfWeek)) {
            return "Каждый день в " + twoDigits(hours) + ":" + twoDigits(minutes) + " " + zone.getId();
        }
        return "Cron-выражение " + cronExpression.trim() + " в " + zone.getId();
    }

    private boolean isNumber(String value) {
        try {
            Integer.parseInt(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private String twoDigits(String value) {
        int parsed = Integer.parseInt(value);
        return parsed < 10 ? "0" + parsed : Integer.toString(parsed);
    }

    private void collectTimingWarnings(CreateScheduledJobRequest request,
                                       JsonNode parameters,
                                       List<ScheduledRunPreview> nextRuns,
                                       List<ScheduleWarning> warnings,
                                       ZoneId zone) {
        warnIfExecutionCanOverlap(request, nextRuns, warnings);
        warnIfPeakBatchWindow(parameters, nextRuns, warnings, zone);
        warnIfScheduledAgentRuntimeLlmCost(request, parameters, nextRuns, warnings);
    }

    private void warnIfExecutionCanOverlap(CreateScheduledJobRequest request,
                                           List<ScheduledRunPreview> nextRuns,
                                           List<ScheduleWarning> warnings) {
        if (nextRuns.size() < 2) {
            return;
        }
        long distanceMs = nextRuns.get(1).scheduledAt().toEpochMilli() - nextRuns.get(0).scheduledAt().toEpochMilli();
        long maxDurationMs = effectiveTimeoutMs(request) * (effectiveMaxRetries(request) + 1);
        if (maxDurationMs > distanceMs) {
            warnings.add(new ScheduleWarning(
                    "overlap_risk",
                    "medium",
                    "Возможное наложение запусков",
                    "Оценочное максимальное время выполнения может превысить интервал между запусками",
                    "Политика таймаута и повторов позволяет запуску оставаться активным дольше интервала расписания.",
                    "maxDurationMs=" + maxDurationMs + ", distanceMs=" + distanceMs,
                    "Сократите таймаут/повторы, увеличьте интервал или явно запретите параллельные запуски обработчика."
            ));
        }
    }

    private void warnIfPeakBatchWindow(JsonNode parameters,
                                       List<ScheduledRunPreview> nextRuns,
                                       List<ScheduleWarning> warnings,
                                       ZoneId zone) {
        if (parameters == null || nextRuns.isEmpty()) {
            return;
        }
        JsonNode batchSize = parameters.get("batchSize");
        if (batchSize == null || !batchSize.canConvertToLong() || batchSize.asLong() < 1_000) {
            return;
        }

        ZonedDateTime firstRun = ZonedDateTime.ofInstant(nextRuns.getFirst().scheduledAt(), zone);
        int hour = firstRun.getHour();
        if (hour >= 1 && hour <= 3) {
            warnings.add(new ScheduleWarning(
                    "peak_window_load",
                    "medium",
                    "Окно пакетной нагрузки",
                    "Этот запуск может совпасть с типичными ночными окнами пакетной нагрузки",
                    "Первый запуск в предпросмотре назначен между 01:00 и 03:59, а размер пакета (batchSize) не меньше 1000.",
                    "localTime=" + firstRun.toLocalTime() + ", batchSize=" + batchSize.asLong(),
                    "Рассмотрите перенос задачи за пределы ночного окна или уменьшение batchSize."
            ));
        }
    }

    private void warnIfScheduledAgentRuntimeLlmCost(CreateScheduledJobRequest request,
                                                    JsonNode parameters,
                                                    List<ScheduledRunPreview> nextRuns,
                                                    List<ScheduleWarning> warnings) {
        if (!ScheduledAgentRuntimeJobHandler.class.getName().equals(request.handlerClass())) {
            return;
        }
        ScheduledExecutionMode mode = scheduledExecutionMode(request, parameters, new ArrayList<>());
        if (mode == null || mode == ScheduledExecutionMode.NO_AGENT) {
            return;
        }
        Long estimatedRunsPerDay = estimateRunsPerDay(request, nextRuns);
        if (estimatedRunsPerDay == null) {
            return;
        }
        String severity = estimatedRunsPerDay > 96 ? "high" : estimatedRunsPerDay > 24 ? "medium" : "low";
        if (mode == ScheduledExecutionMode.AGENT) {
            warnings.add(new ScheduleWarning(
                    "scheduled_agent_llm_cost",
                    severity,
                    "Scheduled agent LLM cost",
                    "AGENT scheduled execution can call the LLM runtime on every tick.",
                    "executionMode is AGENT and the scheduler preview estimates recurring executions.",
                    "estimatedMaxLlmCallsPerDay=" + estimatedRunsPerDay,
                    "Use GATED_AGENT or NO_AGENT when the tick can be decided deterministically."
            ));
            return;
        }
        warnings.add(new ScheduleWarning(
                "scheduled_gated_agent_llm_ceiling",
                severity,
                "Scheduled gated-agent LLM ceiling",
                "GATED_AGENT can skip LLM calls, but the maximum LLM wake rate equals the schedule frequency.",
                "executionMode is GATED_AGENT; every tick runs the gate and may wake the agent.",
                "estimatedMaxLlmCallsPerDay=" + estimatedRunsPerDay,
                "Keep the gate selective and read-only; lower schedule frequency if the upper bound is too high."
        ));
    }

    private Long estimateRunsPerDay(CreateScheduledJobRequest request, List<ScheduledRunPreview> nextRuns) {
        if (JobTriggerType.ONE_TIME.equals(request.triggerType())) {
            return 1L;
        }
        if (JobTriggerType.INTERVAL.equals(request.triggerType()) && request.intervalMs() != null && request.intervalMs() > 0) {
            return Math.max(1L, (long) Math.ceil(86_400_000D / request.intervalMs()));
        }
        if (nextRuns != null && nextRuns.size() >= 2) {
            long distanceMs = nextRuns.get(1).scheduledAt().toEpochMilli() - nextRuns.get(0).scheduledAt().toEpochMilli();
            if (distanceMs > 0) {
                return Math.max(1L, (long) Math.ceil(86_400_000D / distanceMs));
            }
        }
        return null;
    }

    private void validateParameterSchema(CreateScheduledJobRequest request,
                                         JsonNode parameters,
                                         List<FieldValidationError> errors,
                                         List<ScheduleWarning> warnings) {
        if (request.handlerClass() == null || request.handlerClass().isBlank()) {
            return;
        }
        jobHandlerRegistry.findByClassName(request.handlerClass())
                .map(ScheduledJobHandlerDescriptor::parameterSchema)
                .filter(schema -> !schema.isEmpty())
                .ifPresent(schema -> validateSchemaFields(parameters, schema, errors, warnings,
                        jobHandlerRegistry.findByClassName(request.handlerClass())
                                .map(ScheduledJobHandlerDescriptor::allowAdditionalParameters)
                                .orElse(true)));
    }

    private void validateScheduledAgentRuntimeMode(CreateScheduledJobRequest request,
                                                   JsonNode parameters,
                                                   List<FieldValidationError> errors,
                                                   List<ScheduleWarning> warnings) {
        if (!ScheduledAgentRuntimeJobHandler.class.getName().equals(request.handlerClass())) {
            return;
        }
        validateJsonObjectString(request.deterministicParameters(), "deterministicParameters", errors);
        validateJsonObjectString(request.gateParameters(), "gateParameters", errors);
        ScheduledExecutionMode mode = scheduledExecutionMode(request, parameters, errors);
        if (mode == null) {
            return;
        }
        if (mode == ScheduledExecutionMode.NO_AGENT) {
            String handlerClass = firstNonBlank(
                    request.deterministicHandlerClass(),
                    textField(parameters, "noAgentHandlerClass"),
                    textField(parameters, "deterministicHandlerClass")
            );
            if (!hasText(request.deterministicHandlerClass())
                    && hasDifferentHandlers(parameters, "noAgentHandlerClass", "deterministicHandlerClass")) {
                errors.add(new FieldValidationError(
                        "parameters.noAgentHandlerClass",
                        "conflicting_handler",
                        "NO_AGENT handler aliases must point to the same handler"
                ));
                return;
            }
            validateRegisteredResultProducingHandler(
                    handlerClass,
                    hasText(request.deterministicHandlerClass()) ? "deterministicHandlerClass" : "parameters.deterministicHandlerClass",
                    "NO_AGENT requires a registered ResultProducingJobHandler",
                    errors
            );
            warnings.add(new ScheduleWarning(
                    "llm_skipped",
                    "low",
                    "Agent skipped",
                    "NO_AGENT scheduled execution will not call the LLM runtime.",
                    "executionMode is configured as NO_AGENT.",
                    "executionMode=NO_AGENT",
                    "Use this mode only for deterministic registered handlers."
            ));
            return;
        }
        if (mode == ScheduledExecutionMode.GATED_AGENT) {
            validateRegisteredResultProducingHandler(
                    firstNonBlank(request.gateHandlerClass(), textField(parameters, "gateHandlerClass")),
                    hasText(request.gateHandlerClass()) ? "gateHandlerClass" : "parameters.gateHandlerClass",
                    "GATED_AGENT requires a registered gate ResultProducingJobHandler",
                    errors
            );
            warnings.add(new ScheduleWarning(
                    "gated_agent",
                    "low",
                    "Gated agent",
                    "GATED_AGENT will call the LLM runtime only when the gate returns wakeAgent=true.",
                    "executionMode is configured as GATED_AGENT.",
                    "executionMode=GATED_AGENT",
                    "Ensure the gate is read-only and returns the documented wakeAgent contract."
            ));
        }
    }

    private ScheduledExecutionMode scheduledExecutionMode(CreateScheduledJobRequest request,
                                                          JsonNode parameters,
                                                          List<FieldValidationError> errors) {
        if (request.executionMode() != null) {
            return request.executionMode();
        }
        Set<ScheduledExecutionMode> requested = new LinkedHashSet<>();
        JsonNode explicit = parameters == null ? null : parameters.get("executionMode");
        if (explicit != null && !explicit.isNull()) {
            if (!explicit.isTextual()) {
                errors.add(new FieldValidationError(
                        "parameters.executionMode",
                        "invalid_type",
                        "executionMode must be a string"
                ));
                return null;
            }
            ScheduledExecutionMode parsed = parseScheduledExecutionMode(explicit.asText(), errors);
            if (parsed != null) {
                requested.add(parsed);
            }
        }
        collectLegacyModeFlag(parameters, "noAgent", ScheduledExecutionMode.NO_AGENT, requested, errors);
        collectLegacyModeFlag(parameters, "gatedAgent", ScheduledExecutionMode.GATED_AGENT, requested, errors);
        if (requested.size() > 1) {
            errors.add(new FieldValidationError(
                    "parameters.executionMode",
                    "conflicting_execution_mode",
                    "Scheduled execution mode flags are conflicting"
            ));
            return null;
        }
        return requested.stream().findFirst().orElse(ScheduledExecutionMode.AGENT);
    }

    private ScheduledExecutionMode parseScheduledExecutionMode(String value, List<FieldValidationError> errors) {
        if (value == null || value.isBlank()) {
            return ScheduledExecutionMode.AGENT;
        }
        String normalized = value.trim()
                .replace('-', '_')
                .replace(' ', '_')
                .toUpperCase(Locale.ROOT);
        try {
            return ScheduledExecutionMode.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            errors.add(new FieldValidationError(
                    "parameters.executionMode",
                    "not_allowed",
                    "executionMode must be AGENT, NO_AGENT, or GATED_AGENT"
            ));
            return null;
        }
    }

    private void collectLegacyModeFlag(JsonNode parameters,
                                       String fieldName,
                                       ScheduledExecutionMode mode,
                                       Set<ScheduledExecutionMode> requested,
                                       List<FieldValidationError> errors) {
        if (parameters == null) {
            return;
        }
        JsonNode flag = parameters.get(fieldName);
        if (flag == null || flag.isNull()) {
            return;
        }
        Boolean value = booleanField(flag);
        if (value == null) {
            errors.add(new FieldValidationError(
                    "parameters." + fieldName,
                    "invalid_type",
                    fieldName + " must be a boolean"
            ));
            return;
        }
        if (value) {
            requested.add(mode);
        }
    }

    private void validateRegisteredResultProducingHandler(String handlerClass,
                                                          String fieldName,
                                                          String missingMessage,
                                                          List<FieldValidationError> errors) {
        if (handlerClass == null || handlerClass.isBlank()) {
            errors.add(new FieldValidationError(fieldName, "required", missingMessage));
            return;
        }
        if (ScheduledAgentRuntimeJobHandler.class.getName().equals(handlerClass.trim())) {
            errors.add(new FieldValidationError(
                    fieldName,
                    "self_reference",
                    "Deterministic scheduled execution cannot delegate back to ScheduledAgentRuntimeJobHandler"
            ));
            return;
        }
        var handler = jobHandlerRegistry.findHandler(handlerClass);
        if (handler.isEmpty()) {
            errors.add(new FieldValidationError(
                    fieldName,
                    "handler_not_registered",
                    "Handler must be registered in JobHandlerRegistry: " + handlerClass
            ));
            return;
        }
        if (!(handler.get() instanceof ResultProducingJobHandler)) {
            errors.add(new FieldValidationError(
                    fieldName,
                    "invalid_handler_type",
                    "Handler must implement ResultProducingJobHandler: " + handlerClass
            ));
        }
    }

    private void validateJsonObjectString(String value, String fieldName, List<FieldValidationError> errors) {
        if (value == null || value.isBlank()) {
            return;
        }
        try {
            JsonNode node = objectMapper.readTree(value);
            if (!node.isObject()) {
                errors.add(new FieldValidationError(
                        fieldName,
                        "invalid_json_object",
                        fieldName + " must be a JSON object"
                ));
            }
        } catch (JsonProcessingException ex) {
            errors.add(new FieldValidationError(
                    fieldName,
                    "invalid_json",
                    fieldName + " must contain valid JSON: " + ex.getOriginalMessage()
            ));
        }
    }

    private boolean hasDifferentHandlers(JsonNode parameters, String firstField, String secondField) {
        String first = textField(parameters, firstField);
        String second = textField(parameters, secondField);
        return first != null && second != null && !first.equals(second);
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private String textField(JsonNode parameters, String fieldName) {
        if (parameters == null) {
            return null;
        }
        JsonNode value = parameters.get(fieldName);
        if (value != null && value.isTextual() && !value.asText().isBlank()) {
            return value.asText().trim();
        }
        return null;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private Boolean booleanField(JsonNode value) {
        if (value.isBoolean()) {
            return value.asBoolean();
        }
        if (value.isTextual()) {
            String normalized = value.asText().trim().toLowerCase(Locale.ROOT);
            if ("true".equals(normalized)) {
                return true;
            }
            if ("false".equals(normalized)) {
                return false;
            }
        }
        return null;
    }

    private void validateSchemaFields(JsonNode parameters,
                                      List<ParameterSchemaField> schema,
                                      List<FieldValidationError> errors,
                                      List<ScheduleWarning> warnings,
                                      boolean allowAdditionalParameters) {
        Set<String> knownFields = new HashSet<>();
        for (ParameterSchemaField field : schema) {
            knownFields.add(field.name());
            JsonNode value = parameters.get(field.name());
            if (value == null || value.isNull()) {
                if (field.required()) {
                    errors.add(new FieldValidationError(
                            "parameters." + field.name(),
                            "required",
                            "Параметр обязателен"
                    ));
                }
                continue;
            }
            validateSchemaFieldType(field, value, errors);
            validateSchemaFieldRange(field, value, errors);
            validateSchemaFieldAllowedValues(field, value, errors);
        }

        if (!allowAdditionalParameters) {
            parameters.fieldNames().forEachRemaining(fieldName -> {
                if (!knownFields.contains(fieldName)) {
                    warnings.add(new ScheduleWarning(
                            "unknown_parameter",
                            "low",
                            "Неизвестный параметр",
                            "Параметр не объявлен схемой выбранного обработчика: " + fieldName,
                            "Дескриптор обработчика не содержит этот параметр.",
                            "parameter=" + fieldName,
                            "Удалите параметр или добавьте его в схему обработчика, если он поддерживается."
                    ));
                }
            });
        }
    }

    private void validateSchemaFieldType(ParameterSchemaField field,
                                         JsonNode value,
                                         List<FieldValidationError> errors) {
        String type = field.type() == null ? "any" : field.type().toLowerCase();
        boolean valid = switch (type) {
            case "string" -> value.isTextual();
            case "integer" -> value.canConvertToLong();
            case "number" -> value.isNumber();
            case "boolean" -> value.isBoolean();
            case "object" -> value.isObject();
            case "array" -> value.isArray();
            case "any" -> true;
            default -> true;
        };

        if (!valid) {
            errors.add(new FieldValidationError(
                    "parameters." + field.name(),
                    "invalid_type",
                    "Ожидался тип параметра " + type + ", получен " + describeJsonType(value)
            ));
        }
    }

    private String describeJsonType(JsonNode value) {
        if (value.isTextual()) {
            return "строка";
        }
        if (value.isBoolean()) {
            return "логический";
        }
        if (value.isIntegralNumber()) {
            return "целое число";
        }
        if (value.isNumber()) {
            return "число";
        }
        if (value.isObject()) {
            return "объект";
        }
        if (value.isArray()) {
            return "массив";
        }
        if (value.isNull()) {
            return "null";
        }
        return value.getNodeType().name().toLowerCase();
    }

    private void validateSchemaFieldRange(ParameterSchemaField field,
                                          JsonNode value,
                                          List<FieldValidationError> errors) {
        if (!value.isNumber()) {
            return;
        }
        long numeric = value.asLong();
        if (field.min() != null && numeric < field.min()) {
            errors.add(new FieldValidationError(
                    "parameters." + field.name(),
                    "below_min",
                    "Параметр должен быть >= " + field.min()
            ));
        }
        if (field.max() != null && numeric > field.max()) {
            errors.add(new FieldValidationError(
                    "parameters." + field.name(),
                    "above_max",
                    "Параметр должен быть <= " + field.max()
            ));
        }
    }

    private void validateSchemaFieldAllowedValues(ParameterSchemaField field,
                                                  JsonNode value,
                                                  List<FieldValidationError> errors) {
        if (field.allowedValues().isEmpty()) {
            return;
        }
        String actual = value.isTextual() ? value.asText() : value.toString();
        if (!field.allowedValues().contains(actual)) {
            errors.add(new FieldValidationError(
                    "parameters." + field.name(),
                    "not_allowed",
                    "Значение параметра должно быть одним из " + field.allowedValues()
            ));
        }
    }

    private Long estimateDurationMs(CreateScheduledJobRequest request) {
        long base = 30_000L;
        long retries = Math.max(0, effectiveMaxRetries(request));
        return Math.min(effectiveTimeoutMs(request), base + retries * 15_000L);
    }

    private Long effectiveMaxRetries(CreateScheduledJobRequest request) {
        return request.maxRetries() == null ? ScheduleDefaults.DEFAULT_MAX_RETRIES : request.maxRetries();
    }

    private Long effectiveTimeoutMs(CreateScheduledJobRequest request) {
        return request.timeoutMs() == null ? ScheduleDefaults.DEFAULT_TIMEOUT_MS : request.timeoutMs();
    }

    private void validateRetryDelaySequence(String retryDelaySequence, List<FieldValidationError> errors) {
        for (String token : retryDelaySequence.split(",")) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                if (Long.parseLong(trimmed) <= 0) {
                    errors.add(new FieldValidationError("retryDelaySequence", "invalid_retry_delay_sequence", "Все задержки повторов должны быть больше 0 миллисекунд"));
                    return;
                }
            } catch (NumberFormatException ignored) {
                errors.add(new FieldValidationError("retryDelaySequence", "invalid_retry_delay_sequence", "Задержки повторов должны быть числами в миллисекундах через запятую"));
                return;
            }
        }
    }
}
