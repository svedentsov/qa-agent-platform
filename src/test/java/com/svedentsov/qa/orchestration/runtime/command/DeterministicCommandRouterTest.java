package com.svedentsov.qa.orchestration.runtime.command;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class DeterministicCommandRouterTest {

    @Test
    void routesLowRiskRegisteredCommandToExecutor() {
        AtomicBoolean executed = new AtomicBoolean(false);
        DeterministicCommandRouter router = new DeterministicCommandRouter(
                new DeterministicCommandCatalog(),
                List.of(new FakeExecutor(executed, DeterministicCommandValidationResult.ok()))
        );
        DeterministicCommandExtraction command = DeterministicCommandExtraction.updateField(
                DeterministicCommandDomain.TMS,
                "testCase",
                "114830ce-6bb5-43db-811a-01d9cc0c4db0",
                "title",
                "New title",
                "change title to New title",
                "test"
        );

        StepVerifier.create(router.route(new DeterministicCommandExecutionRequest(command)))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.oldValue()).isEqualTo("old");
                    assertThat(result.newValue()).isEqualTo("new");
                })
                .verifyComplete();
        assertThat(executed).isTrue();
    }

    @Test
    void stopsHighRiskRegisteredCommandBeforeExecutor() {
        AtomicBoolean executed = new AtomicBoolean(false);
        DeterministicCommandRouter router = new DeterministicCommandRouter(
                new DeterministicCommandCatalog(),
                List.of(new FakeExecutor(executed, DeterministicCommandValidationResult.ok()))
        );
        DeterministicCommandExtraction command = new DeterministicCommandExtraction(
                DeterministicCommandDomain.SCHEDULE,
                DeterministicCommandIntent.UPDATE_FIELD,
                "scheduledJob",
                "job-1",
                "cron",
                "*/1 * * * *",
                DeterministicCommandRisk.LOW,
                false,
                0.92d,
                "test",
                "update job cron",
                Map.of()
        );

        StepVerifier.create(router.route(new DeterministicCommandExecutionRequest(command)))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.PENDING_CONFIRMATION);
                    assertThat(result.summary()).contains("Требуется подтверждение");
        })
                .verifyComplete();
        assertThat(executed).isFalse();
    }

    @Test
    void routesHighRiskRegisteredCommandAfterConfirmation() {
        AtomicBoolean executed = new AtomicBoolean(false);
        DeterministicCommandRouter router = new DeterministicCommandRouter(
                new DeterministicCommandCatalog(),
                List.of(new FakeExecutor(executed, DeterministicCommandValidationResult.ok()))
        );
        DeterministicCommandExtraction command = new DeterministicCommandExtraction(
                DeterministicCommandDomain.SCHEDULE,
                DeterministicCommandIntent.UPDATE_FIELD,
                "scheduledJob",
                "job-1",
                "cron",
                "*/1 * * * *",
                DeterministicCommandRisk.LOW,
                false,
                0.92d,
                "test",
                "update job cron",
                Map.of()
        );

        StepVerifier.create(router.route(new DeterministicCommandExecutionRequest(
                        command,
                        Map.of(DeterministicCommandExecutionRequest.CONFIRMED_CONTEXT_KEY, true)
                )))
                .assertNext(result -> assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED))
                .verifyComplete();
        assertThat(executed).isTrue();
    }

    @Test
    void rejectsUnregisteredCommandBeforeExecutor() {
        AtomicBoolean executed = new AtomicBoolean(false);
        DeterministicCommandRouter router = new DeterministicCommandRouter(
                new DeterministicCommandCatalog(),
                List.of(new FakeExecutor(executed, DeterministicCommandValidationResult.ok()))
        );
        DeterministicCommandExtraction command = DeterministicCommandExtraction.updateField(
                DeterministicCommandDomain.TMS,
                "unknownTarget",
                "target-1",
                "title",
                "New title",
                "change title",
                "test"
        );

        StepVerifier.create(router.route(new DeterministicCommandExecutionRequest(command)))
                .assertNext(result -> assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.UNSUPPORTED))
                .verifyComplete();
        assertThat(executed).isFalse();
    }

    @Test
    void returnsExecutorValidationFailureBeforeExecution() {
        AtomicBoolean executed = new AtomicBoolean(false);
        DeterministicCommandRouter router = new DeterministicCommandRouter(
                new DeterministicCommandCatalog(),
                List.of(new FakeExecutor(executed, DeterministicCommandValidationResult.invalid("bad command")))
        );
        DeterministicCommandExtraction command = DeterministicCommandExtraction.updateField(
                DeterministicCommandDomain.TMS,
                "testCase",
                "bad-id",
                "title",
                "New title",
                "change title",
                "test"
        );

        StepVerifier.create(router.route(new DeterministicCommandExecutionRequest(command)))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.VALIDATION_FAILED);
                    assertThat(result.summary()).isEqualTo("bad command");
                })
                .verifyComplete();
        assertThat(executed).isFalse();
    }

    private static final class FakeExecutor implements DeterministicCommandExecutor {

        private final AtomicBoolean executed;
        private final DeterministicCommandValidationResult validationResult;

        private FakeExecutor(AtomicBoolean executed, DeterministicCommandValidationResult validationResult) {
            this.executed = executed;
            this.validationResult = validationResult;
        }

        @Override
        public boolean supports(DeterministicCommandExtraction command) {
            return command != null;
        }

        @Override
        public DeterministicCommandValidationResult validate(DeterministicCommandExecutionRequest request) {
            return validationResult;
        }

        @Override
        public Mono<DeterministicCommandExecutionResult> execute(DeterministicCommandExecutionRequest request) {
            executed.set(true);
            return Mono.just(DeterministicCommandExecutionResult.executed("old", "new", Map.of()));
        }
    }
}
