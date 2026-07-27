package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandExecutionRequest;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandExecutionResult;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandExecutionStatus;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandExtraction;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandRouter;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Runtime Deterministic Command Executor, используемый в контуре детерминированных команд agent runtime.
 */
public final class AgentRuntimeDeterministicCommandExecutor {

    static final String CAPABILITY_NAME = "DETERMINISTIC_COMMAND";

    private final DeterministicCommandRouter commandRouter;
    private final ApprovalRequiredHandler approvalRequiredHandler;
    private final ApprovalExecutionDecorator approvalExecutionDecorator;

    public AgentRuntimeDeterministicCommandExecutor(
            DeterministicCommandRouter commandRouter,
            ApprovalRequiredHandler approvalRequiredHandler,
            ApprovalExecutionDecorator approvalExecutionDecorator
    ) {
        this.commandRouter = commandRouter;
        this.approvalRequiredHandler = approvalRequiredHandler;
        this.approvalExecutionDecorator = approvalExecutionDecorator == null
                ? (observation, approvalSatisfied, approvalId, state) -> observation
                : approvalExecutionDecorator;
    }

    public Mono<AgentRuntimeObservation> execute(AgentRuntimeDecision decision, AgentRuntimeState state, UUID taskId) {
        return execute(decision, state, taskId, false, null);
    }

    public Mono<AgentRuntimeObservation> executeApproved(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            String approvalId
    ) {
        return execute(decision, state, taskId, true, approvalId);
    }

    private Mono<AgentRuntimeObservation> execute(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            boolean approvalSatisfied,
            String approvalId
    ) {
        if (commandRouter == null) {
            return Mono.just(failure(
                    "Deterministic command router is unavailable.",
                    Map.of("deterministicCommand", true, "routerUnavailable", true)
            ));
        }
        DeterministicCommandExtraction command;
        try {
            command = command(decision);
        } catch (RuntimeException error) {
            return Mono.just(failure(
                    "Deterministic command payload is invalid.",
                    Map.of(
                            "deterministicCommand", true,
                            "errorType", error.getClass().getSimpleName(),
                            "message", AgentRuntimeLogSanitizer.errorSummary(error)
                    )
            ));
        }
        Map<String, Object> context = new LinkedHashMap<>();
        if (approvalSatisfied) {
            context.put(DeterministicCommandExecutionRequest.CONFIRMED_CONTEXT_KEY, true);
            context.put(DeterministicCommandExecutionRequest.APPROVAL_SATISFIED_CONTEXT_KEY, true);
        }
        if (approvalId != null && !approvalId.isBlank()) {
            context.put("approvalId", approvalId);
        }
        return commandRouter.route(new DeterministicCommandExecutionRequest(command, context, state))
                .flatMap(result -> toObservation(command, result, decision, state, taskId))
                .map(observation -> approvalExecutionDecorator.decorate(
                        observation,
                        approvalSatisfied,
                        approvalId,
                        state
                ));
    }

    private Mono<AgentRuntimeObservation> toObservation(
            DeterministicCommandExtraction command,
            DeterministicCommandExecutionResult result,
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId
    ) {
        if (result != null && result.status() == DeterministicCommandExecutionStatus.PENDING_CONFIRMATION) {
            if (approvalRequiredHandler != null) {
                return approvalRequiredHandler.create(capability(command), approvalDecision(decision, command), state, taskId);
            }
            return Mono.just(observation(command, result));
        }
        return Mono.just(observation(command, result));
    }

    private AgentRuntimeObservation observation(
            DeterministicCommandExtraction command,
            DeterministicCommandExecutionResult result
    ) {
        DeterministicCommandExecutionStatus commandStatus = result == null
                ? DeterministicCommandExecutionStatus.FAILED
                : result.status();
        AgentRuntimeObservation.Status status = switch (commandStatus) {
            case EXECUTED -> AgentRuntimeObservation.Status.SUCCESS;
            case PENDING_CONFIRMATION -> AgentRuntimeObservation.Status.PENDING_APPROVAL;
            case UNSUPPORTED -> AgentRuntimeObservation.Status.UNSUPPORTED;
            default -> AgentRuntimeObservation.Status.FAILURE;
        };
        String summary = result == null ? "Deterministic command returned no result." : result.summary();
        return new AgentRuntimeObservation(
                CAPABILITY_NAME,
                status,
                summary,
                details(command, result),
                "tool",
                "deterministic_command",
                summary,
                plannerMessage(commandStatus, summary)
        );
    }

    private String plannerMessage(DeterministicCommandExecutionStatus status, String summary) {
        if (status == DeterministicCommandExecutionStatus.PENDING_CONFIRMATION) {
            return summary + " Do not execute the side effect until a human approves it.";
        }
        return summary;
    }

    private AgentRuntimeObservation failure(String summary, Map<String, Object> details) {
        Map<String, Object> terminalDetails = new LinkedHashMap<>(
                details == null ? Map.of() : details
        );
        terminalDetails.put("terminalAnswer", true);
        terminalDetails.put("terminalAnswerReason", "DETERMINISTIC_COMMAND_EXECUTION_FAILED");
        return new AgentRuntimeObservation(
                CAPABILITY_NAME,
                AgentRuntimeObservation.Status.FAILURE,
                summary,
                terminalDetails,
                "tool",
                "deterministic_command",
                summary
        );
    }

    private AgentRuntimeDecision approvalDecision(
            AgentRuntimeDecision decision,
            DeterministicCommandExtraction command
    ) {
        if (decision != null && decision.type() == AgentRuntimeDecisionType.DETERMINISTIC_COMMAND) {
            return decision;
        }
        return AgentRuntimeDecision.deterministicCommand(command.toMap(), decision == null ? null : decision.rationale());
    }

    private AgentCapability capability(DeterministicCommandExtraction command) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("deterministicCommand", true);
        metadata.put("domain", command.domain().name());
        metadata.put("intent", command.intent().name());
        metadata.put("targetType", command.targetType());
        metadata.put("risk", command.risk().name());
        return new AgentCapability(
                CAPABILITY_NAME,
                AgentCapabilityType.RUNTIME_ACTION,
                "Executes a validated deterministic state-changing command.",
                CapabilityProfile.AGENT,
                true,
                true,
                true,
                CapabilityAvailability.available(),
                metadata,
                List.of("deterministic-command", command.domain().name().toLowerCase(Locale.ROOT))
        );
    }

    private Map<String, Object> details(
            DeterministicCommandExtraction command,
            DeterministicCommandExecutionResult result
    ) {
        DeterministicCommandExecutionStatus commandStatus = result == null
                ? DeterministicCommandExecutionStatus.FAILED
                : result.status();
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("deterministicCommand", true);
        details.put("command", command.toMap());
        details.put("commandStatus", commandStatus.name());
        details.put("oldValue", result == null ? null : result.oldValue());
        details.put("newValue", result == null ? null : result.newValue());
        if (result != null && result.status() == DeterministicCommandExecutionStatus.EXECUTED) {
            details.put("terminalAnswer", true);
            details.put("terminalAnswerReason", "DETERMINISTIC_COMMAND_EXECUTED");
        }
        if (commandStatus == DeterministicCommandExecutionStatus.VALIDATION_FAILED) {
            details.put("terminalAnswer", true);
            details.put("terminalAnswerReason", "DETERMINISTIC_COMMAND_VALIDATION_FAILED");
        }
        if (commandStatus == DeterministicCommandExecutionStatus.FAILED) {
            details.put("terminalAnswer", true);
            details.put("terminalAnswerReason", "DETERMINISTIC_COMMAND_EXECUTION_FAILED");
        }
        if (commandStatus == DeterministicCommandExecutionStatus.UNSUPPORTED) {
            details.put("terminalAnswer", true);
            details.put("terminalAnswerReason", "DETERMINISTIC_COMMAND_UNSUPPORTED");
        }
        if (result != null && result.details() != null) {
            details.putAll(result.details());
        }
        return details;
    }

    private DeterministicCommandExtraction command(AgentRuntimeDecision decision) {
        if (decision == null) {
            throw new IllegalArgumentException("decision is required");
        }
        return DeterministicCommandExtraction.fromMap(AgentRuntimeDecisionArgumentsSnapshot.from(decision).values());
    }

    /**
     * Задает локальный контракт Approval Required Handler для контура детерминированных команд agent runtime.
     */
    @FunctionalInterface
    public interface ApprovalRequiredHandler {
        Mono<AgentRuntimeObservation> create(
                AgentCapability capability,
                AgentRuntimeDecision decision,
                AgentRuntimeState state,
                UUID taskId
        );
    }

    /**
     * Задает локальный контракт Approval Execution Decorator для контура детерминированных команд agent runtime.
     */
    @FunctionalInterface
    public interface ApprovalExecutionDecorator {
        AgentRuntimeObservation decorate(
                AgentRuntimeObservation observation,
                boolean approvalSatisfied,
                String approvalId,
                AgentRuntimeState state
        );
    }
}
