package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandCatalog;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandDomain;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandExecutionRequest;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandExecutionResult;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandExecutionStatus;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandExecutor;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandExtraction;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandIntent;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandRisk;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandRouter;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeDeterministicCommandExecutorTest {

    @Test
    void createsPendingApprovalForHighRiskCommandBeforeExecution() {
        RecordingCommandExecutor commandExecutor = new RecordingCommandExecutor();
        DeterministicCommandRouter router = new DeterministicCommandRouter(
                new DeterministicCommandCatalog(),
                List.of(commandExecutor)
        );
        AtomicReference<AgentRuntimeDecision> approvalDecision = new AtomicReference<>();
        AgentRuntimeDeterministicCommandExecutor executor = new AgentRuntimeDeterministicCommandExecutor(
                router,
                (capability, decision, state, taskId) -> {
                    approvalDecision.set(decision);
                    return Mono.just(new AgentRuntimeObservation(
                            capability.name(),
                            AgentRuntimeObservation.Status.PENDING_APPROVAL,
                            "approval required",
                            Map.of("approvalId", "approval-1")
                    ));
                },
                (observation, approvalSatisfied, approvalId, state) -> observation
        );
        DeterministicCommandExtraction command = scheduleCommand();

        StepVerifier.create(executor.execute(AgentRuntimeDecision.deterministicCommand(command.toMap(), "update cron"), null, UUID.randomUUID()))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.PENDING_APPROVAL);
                    assertThat(observation.details()).containsEntry("approvalId", "approval-1");
                })
                .verifyComplete();

        assertThat(commandExecutor.executions).hasValue(0);
        assertThat(approvalDecision.get().type()).isEqualTo(AgentRuntimeDecisionType.DETERMINISTIC_COMMAND);
        assertThat(approvalDecision.get().arguments()).containsEntry("domain", DeterministicCommandDomain.SCHEDULE.name());
    }

    @Test
    void approvedExecutionBypassesConfirmationAndRoutesCommand() {
        RecordingCommandExecutor commandExecutor = new RecordingCommandExecutor();
        DeterministicCommandRouter router = new DeterministicCommandRouter(
                new DeterministicCommandCatalog(),
                List.of(commandExecutor)
        );
        AgentRuntimeDeterministicCommandExecutor executor = new AgentRuntimeDeterministicCommandExecutor(
                router,
                (capability, decision, state, taskId) -> Mono.error(new AssertionError("approval handler must not be called")),
                (observation, approvalSatisfied, approvalId, state) -> {
                    Map<String, Object> details = new LinkedHashMap<>(observation.details());
                    details.put("approvalSatisfied", approvalSatisfied);
                    details.put("approvalId", approvalId);
                    return new AgentRuntimeObservation(
                            observation.capabilityName(),
                            observation.status(),
                            observation.summary(),
                            details,
                            observation.messageRole(),
                            observation.messageName(),
                            observation.messageContent(),
                            observation.plannerMessageContent()
                    );
                }
        );
        DeterministicCommandExtraction command = scheduleCommand();
        AgentRuntimeState runtimeState = new AgentRuntimeState(null, null, null, List.of(), 0);

        StepVerifier.create(executor.executeApproved(
                        AgentRuntimeDecision.deterministicCommand(command.toMap(), "update cron"),
                        runtimeState,
                        UUID.randomUUID(),
                        "approval-42"
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.details())
                            .containsEntry("commandStatus", DeterministicCommandExecutionStatus.EXECUTED.name())
                            .containsEntry("confirmed", true)
                            .containsEntry("approvalSatisfied", true)
                            .containsEntry("approvalId", "approval-42");
                })
                .verifyComplete();

        assertThat(commandExecutor.executions).hasValue(1);
        assertThat(commandExecutor.lastRequest.get().confirmed()).isTrue();
        assertThat(commandExecutor.lastRequest.get().runtimeState()).isSameAs(runtimeState);
    }

    @Test
    void invalidPayloadReturnsControlledFailure() {
        DeterministicCommandRouter router = new DeterministicCommandRouter(
                new DeterministicCommandCatalog(),
                List.of(new RecordingCommandExecutor())
        );
        AgentRuntimeDeterministicCommandExecutor executor = new AgentRuntimeDeterministicCommandExecutor(
                router,
                null,
                null
        );
        AgentRuntimeDecision decision = new AgentRuntimeDecision(
                AgentRuntimeDecisionType.DETERMINISTIC_COMMAND,
                "DETERMINISTIC_COMMAND",
                Map.of("intent", "UPDATE_FIELD", "targetType", "testCase"),
                "bad payload"
        );

        StepVerifier.create(executor.execute(decision, null, UUID.randomUUID()))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.details()).containsEntry("deterministicCommand", true);
                })
                .verifyComplete();
    }

    @Test
    void validationFailureIsTerminalAnswerForConversationLoop() {
        DeterministicCommandExecutor commandExecutor = new DeterministicCommandExecutor() {
            @Override
            public boolean supports(DeterministicCommandExtraction command) {
                return true;
            }

            @Override
            public DeterministicCommandValidationResult validate(DeterministicCommandExecutionRequest request) {
                return DeterministicCommandValidationResult.invalid(
                        "Нужно указать проект."
                );
            }

            @Override
            public Mono<DeterministicCommandExecutionResult> execute(DeterministicCommandExecutionRequest request) {
                return Mono.error(new AssertionError("validation failure must stop before execution"));
            }
        };
        DeterministicCommandRouter router = new DeterministicCommandRouter(
                new DeterministicCommandCatalog(),
                List.of(commandExecutor)
        );
        AgentRuntimeDeterministicCommandExecutor executor = new AgentRuntimeDeterministicCommandExecutor(
                router,
                null,
                null
        );

        StepVerifier.create(executor.execute(AgentRuntimeDecision.deterministicCommand(
                        tmsCreateCommandWithoutProject().toMap(),
                        "create test case"
                ), null, UUID.randomUUID()))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.summary())
                            .isEqualTo("Нужно указать проект.");
                    assertThat(observation.details())
                            .containsEntry("commandStatus", DeterministicCommandExecutionStatus.VALIDATION_FAILED.name())
                            .containsEntry("terminalAnswer", true)
                            .containsEntry("terminalAnswerReason", "DETERMINISTIC_COMMAND_VALIDATION_FAILED");
                })
                .verifyComplete();
    }

    @Test
    void executionFailureIsTerminalAndCannotFallBackToAnotherMutatingCapability() {
        DeterministicCommandExecutor commandExecutor = new DeterministicCommandExecutor() {
            @Override
            public boolean supports(DeterministicCommandExtraction command) {
                return true;
            }

            @Override
            public Mono<DeterministicCommandExecutionResult> execute(
                    DeterministicCommandExecutionRequest request
            ) {
                return Mono.error(new IllegalStateException("source handoff failed"));
            }
        };
        AgentRuntimeDeterministicCommandExecutor executor =
                new AgentRuntimeDeterministicCommandExecutor(
                        new DeterministicCommandRouter(
                                new DeterministicCommandCatalog(),
                                List.of(commandExecutor)
                        ),
                        null,
                        null
                );

        StepVerifier.create(executor.execute(
                        AgentRuntimeDecision.deterministicCommand(
                                tmsCreateCommandWithoutProject()
                                        .withTargetId(UUID.randomUUID().toString())
                                        .toMap(),
                                "create test case"
                        ),
                        null,
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status())
                            .isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.details())
                            .containsEntry(
                                    "commandStatus",
                                    DeterministicCommandExecutionStatus.FAILED.name()
                            )
                            .containsEntry("terminalAnswer", true)
                            .containsEntry(
                                    "terminalAnswerReason",
                                    "DETERMINISTIC_COMMAND_EXECUTION_FAILED"
                            );
                })
                .verifyComplete();
    }

    private static DeterministicCommandExtraction scheduleCommand() {
        return new DeterministicCommandExtraction(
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
    }

    private static DeterministicCommandExtraction tmsCreateCommandWithoutProject() {
        return new DeterministicCommandExtraction(
                DeterministicCommandDomain.TMS,
                DeterministicCommandIntent.CREATE,
                "testCase",
                "",
                "title",
                "Login happy path",
                DeterministicCommandRisk.MEDIUM,
                false,
                0.92d,
                "test",
                "create test case",
                Map.of("title", "Login happy path")
        );
    }

    private static final class RecordingCommandExecutor implements DeterministicCommandExecutor {

        private final AtomicInteger executions = new AtomicInteger();
        private final AtomicReference<DeterministicCommandExecutionRequest> lastRequest = new AtomicReference<>();

        @Override
        public boolean supports(DeterministicCommandExtraction command) {
            return command != null;
        }

        @Override
        public Mono<DeterministicCommandExecutionResult> execute(DeterministicCommandExecutionRequest request) {
            executions.incrementAndGet();
            lastRequest.set(request);
            return Mono.just(DeterministicCommandExecutionResult.executed(
                    "old cron",
                    "new cron",
                    Map.of("confirmed", request.confirmed())
            ));
        }
    }
}
