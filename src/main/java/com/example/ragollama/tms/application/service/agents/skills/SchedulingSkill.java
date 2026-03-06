package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.application.service.agents.tools.TestCaseLoaderTool;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Skill для планирования и оркестрации задач.
 * <p>
 * Поддерживает операции:
 * - SCHEDULE_TASK - запланировать задачу
 * - RESCHEDULE_TASK - перепланировать задачу
 * - CANCEL_TASK - отменить задачу
 * - GET_SCHEDULE - получить расписание
 * <p>
 * Комбинирует:
 * - TestCaseLoaderTool для загрузки тест-кейсов
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SchedulingSkill implements AgentSkill<SchedulingSkill.SchedulingContext, SchedulingSkill.SchedulingResult> {

    public static final String NAME = "scheduling";

    private final TestCaseLoaderTool testCaseLoaderTool;
    private final UnifiedLlmClient llmClient;

    /**
     * Хранилище запланированных задач (в памяти для демонстрации).
     * В реальном приложении здесь была бы база данных или планировщик.
     */
    private final Map<String, ScheduledTask> taskStore = new ConcurrentHashMap<>();

    /**
     * Проверяет, может ли skill обработать данную операцию.
     */
    public boolean canHandle(Operation operation) {
        return operation != null;
    }

    /**
     * Проверяет, может ли skill обработать данный контекст.
     */
    public boolean canHandle(SchedulingContext context) {
        return context != null && context.operation() != null;
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Управляет планированием задач: создание, перепланирование, отмена и получение расписания";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(TestCaseLoaderTool.NAME);
    }

    @Override
    public Mono<SchedulingResult> execute(SchedulingContext context, Map<String, AgentTool<?, ?>> tools) {
        if (!canHandle(context)) {
            return Mono.just(SchedulingResult.error("Invalid context or operation"));
        }

        Set<String> missing = getMissingTools(tools);
        if (!missing.isEmpty()) {
            return Mono.just(SchedulingResult.error("Missing required tools: " + missing));
        }

        return switch (context.operation()) {
            case SCHEDULE_TASK -> handleScheduleTask(context);
            case RESCHEDULE_TASK -> handleRescheduleTask(context);
            case CANCEL_TASK -> handleCancelTask(context);
            case GET_SCHEDULE -> handleGetSchedule(context);
        };
    }

    private Mono<SchedulingResult> handleScheduleTask(SchedulingContext context) {
        log.info("Scheduling task: {} at {}", context.taskId(), context.scheduledTime());

        String taskId = context.taskId() != null ? context.taskId() : UUID.randomUUID().toString();
        
        ScheduledTask task = new ScheduledTask(
                taskId,
                context.testCaseId(),
                context.taskName(),
                context.scheduledTime(),
                TaskStatus.SCHEDULED,
                Instant.now(),
                null,
                context.priority() != null ? context.priority() : TaskPriority.NORMAL,
                context.parameters()
        );

        taskStore.put(taskId, task);

        log.info("Task scheduled successfully: {}", taskId);
        
        return Mono.just(SchedulingResult.success(
                taskId,
                "Task scheduled successfully",
                task
        ));
    }

    private Mono<SchedulingResult> handleRescheduleTask(SchedulingContext context) {
        String taskId = context.taskId();
        log.info("Rescheduling task: {} to {}", taskId, context.scheduledTime());

        ScheduledTask existingTask = taskStore.get(taskId);
        if (existingTask == null) {
            return Mono.just(SchedulingResult.error("Task not found: " + taskId));
        }

        if (existingTask.status() == TaskStatus.COMPLETED || existingTask.status() == TaskStatus.CANCELLED) {
            return Mono.just(SchedulingResult.error("Cannot reschedule completed or cancelled task: " + taskId));
        }

        ScheduledTask updatedTask = new ScheduledTask(
                existingTask.id(),
                existingTask.testCaseId(),
                existingTask.name(),
                context.scheduledTime(),
                TaskStatus.SCHEDULED,
                existingTask.createdAt(),
                Instant.now(),
                existingTask.priority(),
                existingTask.parameters()
        );

        taskStore.put(taskId, updatedTask);

        log.info("Task rescheduled successfully: {}", taskId);

        return Mono.just(SchedulingResult.success(
                taskId,
                "Task rescheduled successfully",
                updatedTask
        ));
    }

    private Mono<SchedulingResult> handleCancelTask(SchedulingContext context) {
        String taskId = context.taskId();
        log.info("Cancelling task: {}", taskId);

        ScheduledTask existingTask = taskStore.get(taskId);
        if (existingTask == null) {
            return Mono.just(SchedulingResult.error("Task not found: " + taskId));
        }

        if (existingTask.status() == TaskStatus.COMPLETED) {
            return Mono.just(SchedulingResult.error("Cannot cancel completed task: " + taskId));
        }

        ScheduledTask cancelledTask = new ScheduledTask(
                existingTask.id(),
                existingTask.testCaseId(),
                existingTask.name(),
                existingTask.scheduledTime(),
                TaskStatus.CANCELLED,
                existingTask.createdAt(),
                Instant.now(),
                existingTask.priority(),
                existingTask.parameters()
        );

        taskStore.put(taskId, cancelledTask);

        log.info("Task cancelled successfully: {}", taskId);

        return Mono.just(SchedulingResult.success(
                taskId,
                "Task cancelled successfully",
                cancelledTask
        ));
    }

    private Mono<SchedulingResult> handleGetSchedule(SchedulingContext context) {
        log.info("Getting schedule for date: {}", context.date());

        List<ScheduledTask> tasks = new ArrayList<>();
        
        if (context.taskId() != null) {
            // Получить конкретную задачу
            ScheduledTask task = taskStore.get(context.taskId());
            if (task != null) {
                tasks.add(task);
            }
        } else if (context.date() != null) {
            // Получить задачи на дату
            for (ScheduledTask task : taskStore.values()) {
                if (task.scheduledTime() != null) {
                    Instant dateStart = context.date().atStartOfDay().toInstant(java.time.ZoneOffset.UTC);
                    Instant dateEnd = context.date().plusDays(1).atStartOfDay().toInstant(java.time.ZoneOffset.UTC);
                    
                    if (!task.scheduledTime().isBefore(dateStart) && task.scheduledTime().isBefore(dateEnd)) {
                        tasks.add(task);
                    }
                }
            }
        } else {
            // Вернуть все задачи
            tasks.addAll(taskStore.values());
        }

        // Сортируем по времени
        tasks.sort(Comparator.comparing(ScheduledTask::scheduledTime));

        log.info("Found {} scheduled tasks", tasks.size());

        return Mono.just(SchedulingResult.success(
                null,
                "Schedule retrieved",
                tasks
        ));
    }

    // ==================== Context & Result ====================

    /**
     * Операции планирования.
     */
    public enum Operation {
        SCHEDULE_TASK,
        RESCHEDULE_TASK,
        CANCEL_TASK,
        GET_SCHEDULE
    }

    /**
     * Статус задачи.
     */
    public enum TaskStatus {
        PENDING,
        SCHEDULED,
        RUNNING,
        COMPLETED,
        CANCELLED,
        FAILED
    }

    /**
     * Приоритет задачи.
     */
    public enum TaskPriority {
        LOW,
        NORMAL,
        HIGH,
        CRITICAL
    }

    /**
     * Контекст планирования.
     */
    public record SchedulingContext(
            Operation operation,
            String taskId,
            UUID testCaseId,
            String taskName,
            Instant scheduledTime,
            TaskPriority priority,
            java.time.LocalDate date,
            Map<String, Object> parameters
    ) {
        /**
         * Создаёт контекст для создания задачи.
         */
        public static SchedulingContext scheduleTask(UUID testCaseId, String taskName, 
                                                      Instant scheduledTime, TaskPriority priority) {
            return new SchedulingContext(
                    Operation.SCHEDULE_TASK, null, testCaseId, taskName, scheduledTime, 
                    priority, null, Map.of()
            );
        }

        /**
         * Создаёт контекст для перепланирования задачи.
         */
        public static SchedulingContext rescheduleTask(String taskId, Instant newScheduledTime) {
            return new SchedulingContext(
                    Operation.RESCHEDULE_TASK, taskId, null, null, newScheduledTime, 
                    null, null, Map.of()
            );
        }

        /**
         * Создаёт контекст для отмены задачи.
         */
        public static SchedulingContext cancelTask(String taskId) {
            return new SchedulingContext(
                    Operation.CANCEL_TASK, taskId, null, null, null, 
                    null, null, Map.of()
            );
        }

        /**
         * Создаёт контекст для получения всех задач.
         */
        public static SchedulingContext getSchedule() {
            return new SchedulingContext(
                    Operation.GET_SCHEDULE, null, null, null, null, 
                    null, null, null
            );
        }

        /**
         * Создаёт контекст для получения задачи по ID.
         */
        public static SchedulingContext getSchedule(String taskId) {
            return new SchedulingContext(
                    Operation.GET_SCHEDULE, taskId, null, null, null, 
                    null, null, null
            );
        }

        /**
         * Создаёт контекст для получения задач на дату.
         */
        public static SchedulingContext getSchedule(java.time.LocalDate date) {
            return new SchedulingContext(
                    Operation.GET_SCHEDULE, null, null, null, null, 
                    null, date, null
            );
        }
    }

    /**
     * Результат планирования.
     */
    public record SchedulingResult(
            boolean success,
            String error,
            String taskId,
            String message,
            Object data
    ) {
        /**
         * Успешный результат.
         */
        public static SchedulingResult success(String taskId, String message, Object data) {
            return new SchedulingResult(true, null, taskId, message, data);
        }

        /**
         * Результат с ошибкой.
         */
        public static SchedulingResult error(String error) {
            return new SchedulingResult(false, error, null, null, null);
        }

        /**
         * Проверяет, успешно ли выполнена операция.
         */
        public boolean isSuccess() {
            return success;
        }
    }

    /**
     * Запланированная задача.
     */
    public record ScheduledTask(
            String id,
            UUID testCaseId,
            String name,
            Instant scheduledTime,
            TaskStatus status,
            Instant createdAt,
            Instant updatedAt,
            TaskPriority priority,
            Map<String, Object> parameters
    ) {}
}
