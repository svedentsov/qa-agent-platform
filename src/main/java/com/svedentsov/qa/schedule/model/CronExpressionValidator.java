package com.svedentsov.qa.schedule.model;

import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

@Component
public class CronExpressionValidator {

    public ValidationResult validate(String cronExpression) {
        if (cronExpression == null || cronExpression.isBlank()) {
            return ValidationResult.invalid("CRON expression must not be empty");
        }

        try {
            parse(cronExpression);
            return ValidationResult.valid();
        } catch (IllegalArgumentException e) {
            return ValidationResult.invalid("Invalid CRON expression: " + e.getMessage());
        }
    }

    public CronExpression parse(String cronExpression) {
        return CronExpression.parse(normalize(cronExpression));
    }

    public String normalize(String cronExpression) {
        if (cronExpression == null) {
            throw new IllegalArgumentException("CRON expression must not be empty");
        }

        String normalized = cronExpression.trim().replaceAll("\\s+", " ");
        int fields = normalized.isEmpty() ? 0 : normalized.split(" ").length;
        if (fields == 5) {
            return "0 " + normalized;
        }
        if (fields != 6) {
            throw new IllegalArgumentException("CRON expression must contain 5 or 6 fields");
        }
        return normalized;
    }
}
