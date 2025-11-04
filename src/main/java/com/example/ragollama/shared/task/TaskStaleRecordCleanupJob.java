package com.example.ragollama.shared.task;

import com.example.ragollama.shared.task.model.AsyncTask;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.stream.Collectors;

/**
 * Фоновая задача для очистки "зависших" задач, адаптированная для R2DBC.
 * <p>
 * В этой версии логика определения "зависшей" задачи стала умнее: она
 * проверяет не только статус, но и время последнего обновления.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TaskStaleRecordCleanupJob {

    private final AsyncTaskRepository taskRepository;
    private static final Duration STALE_THRESHOLD = Duration.ofMinutes(10);

    /**
     * Запускает очистку при старте приложения.
     *
     * @param event Событие готовности приложения.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void cleanupOnStartup(ApplicationReadyEvent event) {
        log.info("Запуск очистки 'зависших' задач при старте приложения...");
        cleanupStaleTasks().block(); // Блокируемся, так как это разовая задача при старте
    }

    /**
     * Запускает очистку по расписанию.
     */
    @Scheduled(cron = "0 */15 * * * *") // Запускаем каждые 15 минут, как и раньше
    public void cleanupPeriodically() {
        log.debug("Плановый запуск очистки 'зависших' задач...");
        cleanupStaleTasks().subscribe(
                count -> {
                    if (count > 0) {
                        log.warn("Плановая очистка: {} 'зависших' задач было прервано.", count);
                    } else {
                        log.info("Плановая очистка: 'зависшие' задачи не обнаружены.");
                    }
                },
                error -> log.error("Ошибка при плановой очистке 'зависших' задач.", error)
        );
    }

    /**
     * Основная логика очистки, инкапсулированная в транзакционном, реактивном методе.
     * <p>
     * Находит все задачи в статусе RUNNING, которые не обновлялись дольше, чем
     * {@code STALE_THRESHOLD}, и помечает их как FAILED.
     *
     * @return {@link Mono} с количеством очищенных задач.
     */
    @Transactional
    public Mono<Long> cleanupStaleTasks() {
        final OffsetDateTime threshold = OffsetDateTime.now().minus(STALE_THRESHOLD);

        return taskRepository.findStuckTasks()
                .filter(task -> task.getUpdatedAt().isBefore(threshold))
                .collectList()
                .filter(stuckTasks -> !stuckTasks.isEmpty())
                .flatMap(stuckTasks -> {
                    log.warn("Обнаружено {} 'зависших' задач (не обновлялись с {}). Установка статуса FAILED. ID: {}",
                            stuckTasks.size(), threshold, stuckTasks.stream().map(AsyncTask::getId).collect(Collectors.toList()));
                    stuckTasks.forEach(task -> task.markAsFailed(
                            String.format("Задача прервана по таймауту. Последнее обновление: %s", task.getUpdatedAt())
                    ));
                    return taskRepository.saveAll(stuckTasks).count();
                })
                .defaultIfEmpty(0L);
    }
}
