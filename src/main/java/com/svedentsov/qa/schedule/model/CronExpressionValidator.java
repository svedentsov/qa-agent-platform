package com.svedentsov.qa.schedule.model;

import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

@Component
public class CronExpressionValidator {

    public ValidationResult validate(String cronExpression) {
        if (cronExpression == null || cronExpression.isBlank()) {
            return ValidationResult.invalid("CRON-выражение не должно быть пустым");
        }

        try {
            parse(cronExpression);
            return ValidationResult.valid();
        } catch (IllegalArgumentException e) {
            return ValidationResult.invalid("Некорректное CRON-выражение: " + e.getMessage()
                    + ". Ожидается 5 полей как '0 2 * * *' или 6 полей как '0 0 2 * * *'");
        }
    }

    public CronExpression parse(String cronExpression) {
        return CronExpression.parse(normalize(cronExpression));
    }

    public String normalize(String cronExpression) {
        if (cronExpression == null) {
            throw new IllegalArgumentException("CRON-выражение не должно быть пустым");
        }

        String normalized = cronExpression.trim().replaceAll("\\s+", " ");
        int fields = normalized.isEmpty() ? 0 : normalized.split(" ").length;
        if (fields == 5) {
            return "0 " + normalized;
        }
        if (fields != 6) {
            throw new IllegalArgumentException("CRON-выражение должно содержать 5 или 6 полей");
        }
        return normalized;
    }

    public CronExpressionFormat format(String cronExpression) {
        int fields = countFields(cronExpression);
        if (fields == 5) {
            return CronExpressionFormat.UNIX_5_FIELD;
        }
        if (fields == 6) {
            return CronExpressionFormat.SPRING_6_FIELD;
        }
        throw new IllegalArgumentException("CRON-выражение должно содержать 5 или 6 полей");
    }

    private int countFields(String cronExpression) {
        if (cronExpression == null || cronExpression.trim().isEmpty()) {
            return 0;
        }
        return cronExpression.trim().replaceAll("\\s+", " ").split(" ").length;
    }
}
