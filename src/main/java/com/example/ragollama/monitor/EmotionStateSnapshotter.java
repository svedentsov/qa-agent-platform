package com.example.ragollama.monitor;

import com.example.ragollama.consciousness.AiEmotionStateHistoryRepository;
import com.example.ragollama.consciousness.CoreEmotionStateService;
import com.example.ragollama.consciousness.model.AiEmotionStateHistory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;

import static org.springframework.data.relational.core.query.Criteria.where;
import static org.springframework.data.relational.core.query.Query.query;

/**
 * Фоновый сервис, который периодически делает "снимки" (snapshots)
 * эмоционального состояния AI и сохраняет их в историческую таблицу.
 * <p>
 * Это позволяет отслеживать динамику состояния системы во времени и
 * анализировать тренды. Также включает логику очистки старых записей.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.consciousness.snapshotter.enabled", havingValue = "true")
public class EmotionStateSnapshotter {

    private final CoreEmotionStateService emotionStateService;
    private final AiEmotionStateHistoryRepository historyRepository;
    private final R2dbcEntityTemplate entityTemplate;

    /**
     * По расписанию инициирует создание снимка текущего эмоционального состояния.
     * Этот метод является не-транзакционным триггером.
     */
    @Scheduled(cron = "${app.consciousness.snapshotter.cron}")
    public void takeSnapshot() {
        takeSnapshotReactive()
                .subscribe(
                        null, // onNext не нужен
                        error -> log.error("Ошибка при создании снимка эмоционального состояния.", error)
                );
    }

    /**
     * По расписанию инициирует очистку старых записей из исторической таблицы.
     * Этот метод является не-транзакционным триггером.
     */
    @Scheduled(cron = "${app.consciousness.snapshotter.cleanup-cron}")
    public void cleanupOldSnapshots() {
        cleanupOldSnapshotsReactive()
                .subscribe(
                        deletedCount -> {
                            if (deletedCount > 0) {
                                log.info("Удалено {} старых снимков эмоционального состояния.", deletedCount);
                            }
                        },
                        error -> log.error("Ошибка при очистке старых снимков состояния.", error)
                );
    }

    /**
     * Асинхронно и транзакционно сохраняет снимок состояния в БД.
     * <p>
     * Теперь этот метод корректно создает новую сущность {@link AiEmotionStateHistory}
     * на основе текущего состояния перед сохранением.
     *
     * @return {@link Mono} с сохраненной сущностью.
     */
    @Transactional
    private Mono<AiEmotionStateHistory> takeSnapshotReactive() {
        return emotionStateService.getCurrentState()
                .flatMap(currentState -> {
                    AiEmotionStateHistory historyEntry = AiEmotionStateHistory.builder()
                            .personalityId(currentState.getPersonalityId())
                            .confidence(currentState.getConfidence())
                            .curiosity(currentState.getCuriosity())
                            .fatigue(currentState.getFatigue())
                            .satisfaction(currentState.getSatisfaction())
                            .boredom(currentState.getBoredom())
                            .growth(currentState.getGrowth())
                            .updatedAt(currentState.getUpdatedAt())
                            .build();
                    return historyRepository.save(historyEntry);
                })
                .doOnSuccess(savedState -> log.trace("Создан снимок эмоционального состояния ID: {}", savedState.getId()));
    }

    /**
     * Асинхронно и транзакционно удаляет старые снимки из БД.
     *
     * @return {@link Mono} с количеством удаленных записей.
     */
    @Transactional
    private Mono<Long> cleanupOldSnapshotsReactive() {
        OffsetDateTime cutoff = OffsetDateTime.now().minus(7, ChronoUnit.DAYS);
        log.info("Запуск очистки исторических снимков состояния старше {}", cutoff);

        return entityTemplate.delete(query(where("updated_at").lessThan(cutoff)), AiEmotionStateHistory.class);
    }
}
