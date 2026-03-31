package com.svedentsov.rag.tms.domain.requirement.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Сервис для управления активными задачами сопоставления требований.
 * Позволяет отменять длительные AI-задачи по запросу клиента.
 */
@Slf4j
@Service
public class RequirementMatchingTaskService {

    private final Map<UUID, TaskContext> activeTasks = new ConcurrentHashMap<>();

    /**
     * Регистрирует новую задачу.
     *
     * @param taskId ID задачи
     */
    public void registerTask(UUID taskId) {
        TaskContext context = new TaskContext(taskId);
        activeTasks.put(taskId, context);
        log.info("Task registered: {}", taskId);
    }

    /**
     * Отменяет задачу по ID.
     *
     * @param taskId ID задачи
     * @return true если задача была отменена, false если задача не найдена
     */
    public boolean cancelTask(UUID taskId) {
        TaskContext context = activeTasks.get(taskId);
        if (context != null) {
            context.cancel();
            log.info("Task cancelled: {}", taskId);
            return true;
        }
        log.warn("Task not found for cancellation: {}", taskId);
        return false;
    }

    /**
     * Проверяет, отменена ли задача.
     *
     * @param taskId ID задачи
     * @return true если задача отменена
     */
    public boolean isCancelled(UUID taskId) {
        TaskContext context = activeTasks.get(taskId);
        return context != null && context.isCancelled();
    }

    /**
     * Проверяет, существует ли активная задача.
     *
     * @param taskId ID задачи
     * @return true если задача существует и активна
     */
    public boolean isActive(UUID taskId) {
        return activeTasks.containsKey(taskId);
    }

    /**
     * Возвращает Mono, который завершится при отмене задачи.
     * Используется для прерывания длительных операций через takeUntilOther.
     *
     * @param taskId ID задачи
     * @return Mono, который завершится при отмене, или Mono.never() если задача не найдена
     */
    public Mono<Void> getCancelMono(UUID taskId) {
        if (taskId == null) {
            return Mono.never();
        }
        TaskContext context = activeTasks.get(taskId);
        if (context == null) {
            return Mono.never();
        }
        return context.cancelledMono();
    }

    /**
     * Удаляет задачу из реестра.
     *
     * @param taskId ID задачи
     */
    public void unregisterTask(UUID taskId) {
        TaskContext context = activeTasks.remove(taskId);
        if (context != null) {
            context.cancel();
        }
    }

    /**
     * Контекст активной задачи.
     */
    private static class TaskContext {
        private final UUID taskId;
        private final Sinks.One<Void> cancelSink = Sinks.one();
        private volatile boolean cancelled = false;

        TaskContext(UUID taskId) {
            this.taskId = taskId;
        }

        void cancel() {
            this.cancelled = true;
            cancelSink.tryEmitEmpty();
        }

        boolean isCancelled() {
            return cancelled;
        }

        Mono<Void> cancelledMono() {
            return cancelSink.asMono();
        }
    }
}