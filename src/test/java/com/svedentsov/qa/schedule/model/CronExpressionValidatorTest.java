package com.svedentsov.qa.schedule.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CronExpressionValidatorTest {

    private final CronExpressionValidator validator = new CronExpressionValidator();

    @Test
    void shouldAcceptFiveFieldCronExpression() {
        ValidationResult result = validator.validate("0 2 * * *");

        assertTrue(result.isValid());
    }

    @Test
    void shouldRejectInvalidCronExpression() {
        ValidationResult result = validator.validate("broken");

        assertFalse(result.isValid());
    }
}
