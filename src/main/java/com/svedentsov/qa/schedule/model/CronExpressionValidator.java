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
            CronExpression.parse(cronExpression);
            return ValidationResult.valid();
        } catch (IllegalArgumentException e) {
            return ValidationResult.invalid("Invalid CRON expression: " + e.getMessage());
        }
    }
}
