package com.svedentsov.qa.orchestration.runtime.control;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ConcurrentMap;

/**
 * In-memory очередь управляющих команд, которые должен увидеть активный агентский цикл.
 *
 * <p>Команды индексируются одновременно по taskId и sessionId, а drain удаляет их из очереди,
 * чтобы отмена, корректировка и подтверждение не применялись повторно на следующих итерациях.</p>
 */
@Service
public class AgentRuntimeControlInbox {

    private static final String TASK_PREFIX = "task:";
    private static final String SESSION_PREFIX = "session:";

    private final ConcurrentMap<String, ConcurrentLinkedQueue<AgentRuntimeControlCommand>> commands = new ConcurrentHashMap<>();

    public void enqueue(AgentRuntimeControlCommand command) {
        if (command == null || !command.mutatesExecution()) {
            return;
        }
        keys(command.taskId(), command.sessionId()).forEach(key ->
                commands.computeIfAbsent(key, ignored -> new ConcurrentLinkedQueue<>()).add(command)
        );
    }

    public List<AgentRuntimeControlCommand> drain(UUID taskId, UUID sessionId) {
        Set<AgentRuntimeControlCommand> drained = new LinkedHashSet<>();
        for (String key : keys(taskId, sessionId)) {
            ConcurrentLinkedQueue<AgentRuntimeControlCommand> queue = commands.get(key);
            if (queue == null) {
                continue;
            }
            AgentRuntimeControlCommand command;
            while ((command = queue.poll()) != null) {
                drained.add(command);
            }
            if (queue.isEmpty()) {
                commands.remove(key, queue);
            }
        }
        return List.copyOf(drained);
    }

    private List<String> keys(UUID taskId, UUID sessionId) {
        List<String> keys = new ArrayList<>(2);
        if (taskId != null) {
            keys.add(TASK_PREFIX + taskId);
        }
        if (sessionId != null) {
            keys.add(SESSION_PREFIX + sessionId);
        }
        return keys;
    }
}
