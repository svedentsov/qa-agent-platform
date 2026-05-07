package com.svedentsov.qa.schedule.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import com.svedentsov.qa.schedule.model.ScheduleDefaults;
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
import java.util.List;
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
            errors.add(new FieldValidationError("timeZone", "invalid_timezone", "Unknown time zone: " + request.timeZone()));
            return ZoneId.of(ScheduleCalculationService.DEFAULT_TIME_ZONE);
        }
    }

    private void validateRequired(CreateScheduledJobRequest request, List<FieldValidationError> errors) {
        if (request.name() == null || request.name().isBlank()) {
            errors.add(new FieldValidationError("name", "required", "Name must not be empty"));
        }
        if (request.triggerType() == null) {
            errors.add(new FieldValidationError("triggerType", "required", "Trigger type is required"));
        }
        if (request.handlerClass() == null || request.handlerClass().isBlank()) {
            errors.add(new FieldValidationError("handlerClass", "required", "Handler class must not be empty"));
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
                errors.add(new FieldValidationError("intervalMs", "invalid_interval", "Interval must be greater than 0 milliseconds"));
            } else if (request.intervalMs() < 1_000) {
                errors.add(new FieldValidationError("intervalMs", "interval_too_small", "Interval must be at least 1000 milliseconds"));
            } else if (request.intervalMs() < 60_000) {
                warnings.add(new ScheduleWarning(
                        "frequent_schedule",
                        "medium",
                        "Frequent schedule",
                        "Frequent interval can create scheduler pressure",
                        "The interval is below one minute.",
                        "intervalMs=" + request.intervalMs(),
                        "Use an interval of at least 60000 ms for routine background jobs."
                ));
            }
        }

        if (JobTriggerType.ONE_TIME.equals(request.triggerType())) {
            if (request.executeAt() == null || request.executeAt().isBlank()) {
                errors.add(new FieldValidationError("executeAt", "required", "ExecuteAt timestamp is required for one-time job"));
            } else {
                try {
                    Instant executeAt = calculationService.parseExecuteAt(request.executeAt(), zone);
                    if (executeAt == null || !executeAt.isAfter(now)) {
                        errors.add(new FieldValidationError("executeAt", "date_in_past", "One-time execution date must be in the future"));
                    }
                } catch (DateTimeParseException e) {
                    errors.add(new FieldValidationError("executeAt", "invalid_datetime", "ExecuteAt timestamp is invalid"));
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
                            "Frequent schedule",
                            "Frequent CRON schedule can create scheduler pressure",
                            "The first two CRON runs are less than one minute apart.",
                            "distanceMs=" + distanceMs,
                            "Relax the CRON expression or move high-volume work to a less frequent schedule."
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
            errors.add(new FieldValidationError("parameters", "invalid_json", "Invalid JSON parameters: " + e.getOriginalMessage()));
            return null;
        }
    }

    private void validateReliability(CreateScheduledJobRequest request,
                                     List<FieldValidationError> errors,
                                     List<ScheduleWarning> warnings) {
        if (request.maxRetries() != null && request.maxRetries() < 0) {
            errors.add(new FieldValidationError("maxRetries", "invalid_retries", "Max retries must be greater than or equal to 0"));
        }
        if (request.maxRetries() != null && request.maxRetries() > 5) {
            warnings.add(new ScheduleWarning(
                    "high_retry_count",
                    "medium",
                    "High retry count",
                    "High retry count can increase total execution time",
                    "The configured retry count is above the recommended operational limit.",
                    "maxRetries=" + request.maxRetries(),
                    "Keep retries at 5 or below unless the handler is idempotent and cheap to run."
            ));
        }
        if (request.timeoutMs() != null && request.timeoutMs() <= 0) {
            errors.add(new FieldValidationError("timeoutMs", "invalid_timeout", "Timeout must be greater than 0 milliseconds"));
        }
        if (request.timeoutMs() != null && request.timeoutMs() > 600_000) {
            warnings.add(new ScheduleWarning(
                    "high_timeout",
                    "medium",
                    "Long timeout",
                    "Long timeout can keep scheduler capacity occupied",
                    "The configured timeout is above ten minutes.",
                    "timeoutMs=" + request.timeoutMs(),
                    "Reduce timeout or move the task to a dedicated worker pool if long execution is expected."
            ));
        }
    }

    private void collectParameterWarnings(JsonNode parameters, List<ScheduleWarning> warnings) {
        JsonNode batchSize = parameters.get("batchSize");
        if (batchSize != null && batchSize.canConvertToLong() && batchSize.asLong() > 1_000) {
            warnings.add(new ScheduleWarning(
                    "high_batch_size",
                    "medium",
                    "Large batch size",
                    "Large batchSize can increase storage and network load",
                    "The submitted parameters request a batch larger than the default safe range.",
                    "batchSize=" + batchSize.asLong(),
                    "Use batchSize <= 1000 unless the handler has dedicated capacity."
            ));
        }

        JsonNode source = parameters.get("source");
        if (source != null && source.isTextual() && !source.asText().isBlank() && !"internal".equalsIgnoreCase(source.asText())) {
            warnings.add(new ScheduleWarning(
                    "external_source",
                    "low",
                    "External source",
                    "Task depends on an external source: " + source.asText(),
                    "The parameter source is not marked as internal.",
                    "source=" + source.asText(),
                    "Check credentials, network access and external rate limits before enabling the schedule."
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
                    "Schedule preview must contain only future executions"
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
            return "Every day at " + twoDigits(hours) + ":" + twoDigits(minutes) + " " + zone.getId();
        }
        return "CRON " + cronExpression.trim() + " in " + zone.getId();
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
                    "Possible overlapping runs",
                    "Estimated maximum execution time can exceed the distance between scheduled runs",
                    "Timeout and retry policy allow a run to stay active longer than the schedule interval.",
                    "maxDurationMs=" + maxDurationMs + ", distanceMs=" + distanceMs,
                    "Reduce timeout/retries, increase the interval or make the handler explicitly non-overlapping."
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
                    "Batch load window",
                    "This run can coincide with common nightly batch load windows",
                    "The first preview run is scheduled between 01:00 and 03:59 and batchSize is at least 1000.",
                    "localTime=" + firstRun.toLocalTime() + ", batchSize=" + batchSize.asLong(),
                    "Consider moving the job outside the nightly batch window or lowering batchSize."
            ));
        }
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
                            "Parameter is required"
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
                            "Unknown parameter",
                            "Parameter is not declared by the selected handler schema: " + fieldName,
                            "The handler descriptor does not list this parameter.",
                            "parameter=" + fieldName,
                            "Remove the parameter or add it to the handler schema if it is supported."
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
                    "Expected parameter type " + type + " but got " + describeJsonType(value)
            ));
        }
    }

    private String describeJsonType(JsonNode value) {
        if (value.isTextual()) {
            return "string";
        }
        if (value.isBoolean()) {
            return "boolean";
        }
        if (value.isIntegralNumber()) {
            return "integer";
        }
        if (value.isNumber()) {
            return "number";
        }
        if (value.isObject()) {
            return "object";
        }
        if (value.isArray()) {
            return "array";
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
                    "Parameter must be >= " + field.min()
            ));
        }
        if (field.max() != null && numeric > field.max()) {
            errors.add(new FieldValidationError(
                    "parameters." + field.name(),
                    "above_max",
                    "Parameter must be <= " + field.max()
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
                    "Parameter value must be one of " + field.allowedValues()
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
}
