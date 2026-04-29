package com.svedentsov.qa.schedule.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.schedule.dto.CreateScheduledJobRequest;
import com.svedentsov.qa.schedule.dto.ExecutionEstimate;
import com.svedentsov.qa.schedule.dto.FieldValidationError;
import com.svedentsov.qa.schedule.dto.ReliabilityPreview;
import com.svedentsov.qa.schedule.dto.SchedulePreviewResponse;
import com.svedentsov.qa.schedule.dto.ScheduleWarning;
import com.svedentsov.qa.schedule.dto.ScheduledRunPreview;
import com.svedentsov.qa.schedule.model.CronExpressionValidator;
import com.svedentsov.qa.schedule.model.JobHandlerValidator;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.ValidationResult;
import org.springframework.stereotype.Service;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

@Service
public class ScheduleValidationService {

    private static final long DEFAULT_TIMEOUT_MS = 300_000L;
    private static final long DEFAULT_MAX_RETRIES = 3L;

    private final ObjectMapper objectMapper;
    private final CronExpressionValidator cronExpressionValidator;
    private final JobHandlerValidator jobHandlerValidator;
    private final ScheduleCalculationService calculationService;

    public ScheduleValidationService(ObjectMapper objectMapper,
                                     CronExpressionValidator cronExpressionValidator,
                                     JobHandlerValidator jobHandlerValidator,
                                     ScheduleCalculationService calculationService) {
        this.objectMapper = objectMapper;
        this.cronExpressionValidator = cronExpressionValidator;
        this.jobHandlerValidator = jobHandlerValidator;
        this.calculationService = calculationService;
    }

    public SchedulePreviewResponse validateAndPreview(CreateScheduledJobRequest request, int previewCount) {
        return validateAndPreview(request, previewCount, Instant.now());
    }

    public SchedulePreviewResponse validateAndPreview(CreateScheduledJobRequest request, int previewCount, Instant now) {
        List<FieldValidationError> errors = new ArrayList<>();
        List<ScheduleWarning> warnings = new ArrayList<>();
        ZoneId zone = validateTimeZone(request, errors);

        validateRequired(request, errors);
        validateTrigger(request, errors, warnings, zone, now);
        validateHandler(request, errors);
        JsonNode parameters = validateParameters(request, errors);
        validateReliability(request, errors, warnings);

        if (parameters != null) {
            collectParameterWarnings(parameters, warnings);
        }

        List<ScheduledRunPreview> nextRuns = List.of();
        if (errors.isEmpty() && request.triggerType() != null) {
            try {
                nextRuns = calculationService.preview(request, Math.max(1, previewCount), now);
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
                new ReliabilityPreview(effectiveMaxRetries(request), effectiveTimeoutMs(request), request.enabled())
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
                warnings.add(new ScheduleWarning("frequent_schedule", "medium", "Frequent interval can create scheduler pressure"));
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
                    warnings.add(new ScheduleWarning("frequent_schedule", "medium", "Frequent CRON schedule can create scheduler pressure"));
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
            warnings.add(new ScheduleWarning("high_retry_count", "medium", "High retry count can increase total execution time"));
        }
        if (request.timeoutMs() != null && request.timeoutMs() <= 0) {
            errors.add(new FieldValidationError("timeoutMs", "invalid_timeout", "Timeout must be greater than 0 milliseconds"));
        }
        if (request.timeoutMs() != null && request.timeoutMs() > 600_000) {
            warnings.add(new ScheduleWarning("high_timeout", "medium", "Long timeout can keep scheduler capacity occupied"));
        }
    }

    private void collectParameterWarnings(JsonNode parameters, List<ScheduleWarning> warnings) {
        JsonNode batchSize = parameters.get("batchSize");
        if (batchSize != null && batchSize.canConvertToLong() && batchSize.asLong() > 1_000) {
            warnings.add(new ScheduleWarning("high_batch_size", "medium", "Large batchSize can increase storage and network load"));
        }

        JsonNode source = parameters.get("source");
        if (source != null && source.isTextual() && !source.asText().isBlank() && !"internal".equalsIgnoreCase(source.asText())) {
            warnings.add(new ScheduleWarning("external_source", "low", "Task depends on an external source: " + source.asText()));
        }
    }

    private Long estimateDurationMs(CreateScheduledJobRequest request) {
        long base = 30_000L;
        long retries = Math.max(0, effectiveMaxRetries(request));
        return Math.min(effectiveTimeoutMs(request), base + retries * 15_000L);
    }

    private Long effectiveMaxRetries(CreateScheduledJobRequest request) {
        return request.maxRetries() == null ? DEFAULT_MAX_RETRIES : request.maxRetries();
    }

    private Long effectiveTimeoutMs(CreateScheduledJobRequest request) {
        return request.timeoutMs() == null ? DEFAULT_TIMEOUT_MS : request.timeoutMs();
    }
}
