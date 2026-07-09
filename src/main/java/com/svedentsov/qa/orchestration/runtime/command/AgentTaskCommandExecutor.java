package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTask;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskLeaseRepository;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskRepository;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskStatus;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Task Command Executor, используемый в контуре детерминированных команд agent runtime.
 */
@Component
public class AgentTaskCommandExecutor implements DeterministicCommandExecutor {

    private static final String STATUS_FIELD = "status";
    private static final EnumSet<AgentTaskStatus> MANUAL_STATUSES = EnumSet.of(
            AgentTaskStatus.QUEUED,
            AgentTaskStatus.BLOCKED,
            AgentTaskStatus.CANCELLED
    );

    private final AgentTaskRepository taskRepository;
    private final AgentTaskLeaseRepository leaseRepository;

    public AgentTaskCommandExecutor(
            AgentTaskRepository taskRepository,
            AgentTaskLeaseRepository leaseRepository
    ) {
        this.taskRepository = taskRepository;
        this.leaseRepository = leaseRepository;
    }

    @Override
    public boolean supports(DeterministicCommandExtraction command) {
        return command != null
                && command.domain() == DeterministicCommandDomain.AGENT_TASK_BOARD
                && "agentTask".equals(command.targetType())
                && (command.intent() == DeterministicCommandIntent.UPDATE_STATUS
                || command.intent() == DeterministicCommandIntent.DELETE);
    }

    @Override
    public DeterministicCommandValidationResult validate(DeterministicCommandExecutionRequest request) {
        DeterministicCommandExtraction command = request.command();
        if (!MultilingualCommandText.hasText(command.targetId())) {
            return DeterministicCommandValidationResult.invalid("Agent task id is required.");
        }
        if (parseId(command.targetId()) == null) {
            return DeterministicCommandValidationResult.invalid("Agent task id must be UUID.");
        }
        if (command.intent() == DeterministicCommandIntent.UPDATE_STATUS) {
            if (MultilingualCommandText.hasText(command.field()) && !STATUS_FIELD.equals(command.field())) {
                return DeterministicCommandValidationResult.invalid("Only agent task status can be updated.");
            }
            AgentTaskStatus status = parseStatus(command.value());
            if (status == null) {
                return DeterministicCommandValidationResult.invalid("Agent task status is not supported: " + command.value() + ".");
            }
            if (!MANUAL_STATUSES.contains(status)) {
                return DeterministicCommandValidationResult.invalid("Manual agent task status update supports only QUEUED, BLOCKED or CANCELLED.");
            }
        }
        return DeterministicCommandValidationResult.ok();
    }

    @Override
    public Mono<DeterministicCommandExecutionResult> execute(DeterministicCommandExecutionRequest request) {
        DeterministicCommandExtraction command = request.command();
        UUID id = parseId(command.targetId());
        if (command.intent() == DeterministicCommandIntent.UPDATE_STATUS) {
            return updateStatus(id, command);
        }
        if (command.intent() == DeterministicCommandIntent.DELETE) {
            return delete(id, command);
        }
        return Mono.just(DeterministicCommandExecutionResult.unsupported(
                "Unsupported agent task command: " + command.intent() + "."
        ));
    }

    private Mono<DeterministicCommandExecutionResult> updateStatus(UUID id, DeterministicCommandExtraction command) {
        AgentTaskStatus nextStatus = parseStatus(command.value());
        return taskRepository.findById(id)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Agent task not found: " + id)))
                .flatMap(existing -> {
                    AgentTaskStatus oldStatus = existing.getStatus();
                    existing.setStatus(nextStatus);
                    existing.setUpdatedAt(Instant.now());
                    if (nextStatus == AgentTaskStatus.BLOCKED && !MultilingualCommandText.hasText(existing.getBlockedReason())) {
                        existing.setBlockedReason("Blocked by deterministic command.");
                    }
                    if (nextStatus != AgentTaskStatus.BLOCKED) {
                        existing.setBlockedReason(null);
                    }
                    Mono<Void> leaseCleanup = terminalOrQueued(nextStatus)
                            ? leaseRepository.deleteById(id).onErrorResume(error -> Mono.empty())
                            : Mono.empty();
                    return taskRepository.save(existing)
                            .delayUntil(saved -> leaseCleanup)
                            .map(saved -> DeterministicCommandExecutionResult.executed(
                                    oldStatus,
                                    saved.getStatus(),
                                    details(command, id, "update_status")
                            ));
                });
    }

    private Mono<DeterministicCommandExecutionResult> delete(UUID id, DeterministicCommandExtraction command) {
        return taskRepository.findById(id)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Agent task not found: " + id)))
                .flatMap(existing -> leaseRepository.deleteById(id)
                        .onErrorResume(error -> Mono.empty())
                        .then(taskRepository.deleteById(id))
                        .thenReturn(DeterministicCommandExecutionResult.executed(
                                snapshot(existing),
                                null,
                                details(command, id, "delete")
                        )));
    }

    private boolean terminalOrQueued(AgentTaskStatus status) {
        return status == AgentTaskStatus.CANCELLED
                || status == AgentTaskStatus.BLOCKED
                || status == AgentTaskStatus.QUEUED;
    }

    private Map<String, Object> details(DeterministicCommandExtraction command, UUID id, String action) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("domain", command.domain().name());
        details.put("intent", command.intent().name());
        details.put("targetType", command.targetType());
        details.put("agentTaskId", id.toString());
        details.put("action", action);
        if (command.intent() == DeterministicCommandIntent.UPDATE_STATUS) {
            details.put("field", STATUS_FIELD);
        }
        return Map.copyOf(details);
    }

    private Map<String, Object> snapshot(AgentTask task) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("id", task.getId().toString());
        snapshot.put("status", task.getStatus() == null ? "" : task.getStatus().name());
        putIfPresent(snapshot, "boardId", task.getBoardId());
        putIfPresent(snapshot, "assignedAgent", task.getAssignedAgent());
        return Map.copyOf(snapshot);
    }

    private void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, String.valueOf(value));
        }
    }

    private UUID parseId(String value) {
        if (!MultilingualCommandText.hasText(value)) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private AgentTaskStatus parseStatus(String value) {
        if (!MultilingualCommandText.hasText(value)) {
            return null;
        }
        String normalized = MultilingualCommandText.normalizeEnumToken(value)
                .replace('-', '_')
                .replace(' ', '_')
                .toUpperCase(java.util.Locale.ROOT);
        return switch (normalized) {
            case "QUEUE", "REQUEUE", "QUEUED", "В_ОЧЕРЕДЬ" -> AgentTaskStatus.QUEUED;
            case "BLOCK", "BLOCKED", "ЗАБЛОКИРОВАНА" -> AgentTaskStatus.BLOCKED;
            case "CANCEL", "CANCELLED", "CANCELED", "ОТМЕНЕНА" -> AgentTaskStatus.CANCELLED;
            default -> {
                try {
                    yield AgentTaskStatus.valueOf(normalized);
                } catch (IllegalArgumentException ignored) {
                    yield null;
                }
            }
        };
    }
}
