package com.svedentsov.qa.schedule.model;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JobHandlerValidatorTest {

    private final JobHandlerValidator validator = new JobHandlerValidator();

    @Test
    void shouldAcceptRunnableHandler() {
        ValidationResult result = validator.validate(TestRunnableHandler.class.getName());

        assertTrue(result.isValid());
    }

    @Test
    void shouldRejectUnsupportedHandler() {
        ValidationResult result = validator.validate(UnsupportedHandler.class.getName());

        assertFalse(result.isValid());
    }

    @Test
    void shouldRejectDisabledRegisteredHandler() {
        JobHandlerRegistry registry = new JobHandlerRegistry(List.of(new DisabledHandler()));
        JobHandlerValidator registryValidator = new JobHandlerValidator(registry);

        ValidationResult result = registryValidator.validate(DisabledHandler.class.getName());

        assertFalse(result.isValid());
    }

    public static class TestRunnableHandler implements Runnable {
        public TestRunnableHandler() {
        }

        @Override
        public void run() {
        }
    }

    public static class UnsupportedHandler {
        public UnsupportedHandler() {
        }
    }

    public static class DisabledHandler implements JobHandler, JobHandlerMetadata {
        @Override
        public void execute(com.svedentsov.qa.schedule.entity.ScheduledJob job) {
        }

        @Override
        public boolean enabled() {
            return false;
        }
    }
}
