package com.example.ragollama.tms.application.service;

import com.example.ragollama.tms.api.dto.DuplicateScanDtos.ActionType;
import com.example.ragollama.tms.api.dto.DuplicateScanDtos.DuplicatePair;
import com.example.ragollama.tms.domain.testcase.entity.DuplicateScanSession;
import com.example.ragollama.tms.domain.testcase.entity.TestCase;
import com.example.ragollama.tms.domain.testcase.entity.TestCasePair;
import com.example.ragollama.tms.domain.testcase.model.TestCaseStatus;
import com.example.ragollama.tms.domain.testcase.repository.DuplicateScanSessionRepository;
import com.example.ragollama.tms.domain.testcase.repository.TestCasePairRepository;
import com.example.ragollama.tms.domain.testcase.repository.TestCaseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Сервис для сохранения результатов сканирования дубликатов.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DuplicateScanPersistenceService {

    private final DuplicateScanSessionRepository sessionRepository;
    private final TestCasePairRepository pairRepository;
    private final TestCaseRepository testCaseRepository;
    private final ObjectMapper objectMapper;
    private final R2dbcEntityTemplate entityTemplate;

    /**
     * Создаёт новую сессию сканирования.
     */
    public Mono<DuplicateScanSession> createSession(
            UUID projectId,
            double similarityThreshold,
            boolean includeActions,
            boolean autoApply) {
        DuplicateScanSession session = DuplicateScanSession.create(
                projectId, similarityThreshold, includeActions, autoApply);
        // Используем insert вместо save, чтобы избежать UPDATE
        return entityTemplate.insert(session)
                .doOnNext(saved -> log.info("Создана сессия сканирования: {}", saved.getId()));
    }

    /**
     * Запускает сессию сканирования.
     */
    public Mono<DuplicateScanSession> startSession(UUID sessionId) {
        return sessionRepository.findById(sessionId)
                .flatMap(session -> {
                    session.markAsInProgress();
                    return sessionRepository.save(session);
                })
                .doOnNext(session -> log.info("Сессия {} запущена", sessionId));
    }

    /**
     * Завершает сессию сканирования.
     */
    public Mono<DuplicateScanSession> completeSession(
            UUID sessionId,
            int totalScanned,
            int duplicatesFound) {
        return sessionRepository.findById(sessionId)
                .flatMap(session -> {
                    session.markAsCompleted(totalScanned, duplicatesFound);
                    return sessionRepository.save(session);
                })
                .doOnNext(session -> log.info("Сессия {} завершена: просканировано {}, найдено дубликатов {}",
                        sessionId, totalScanned, duplicatesFound));
    }

    /**
     * Завершает сессию с ошибкой.
     */
    public Mono<DuplicateScanSession> failSession(UUID sessionId, String errorMessage) {
        return sessionRepository.findById(sessionId)
                .flatMap(session -> {
                    session.markAsFailed(errorMessage);
                    return sessionRepository.save(session);
                })
                .doOnNext(session -> log.error("Сессия {} завершилась с ошибкой: {}", sessionId, errorMessage));
    }

    /**
     * Сохраняет пару дубликатов.
     */
    public Mono<TestCasePair> saveDuplicatePair(
            DuplicatePair pair,
            UUID projectId,
            UUID sessionId) {

        TestCasePair entity = TestCasePair.createDuplicatePair(
                pair.testCaseAId(),
                pair.testCaseBId(),
                projectId,
                sessionId,
                (float) pair.similarityScore(),
                pair.category(),
                String.join("; ", pair.matchReasons()),
                pair.recommendedAction() != null ? pair.recommendedAction().action() : ActionType.NEEDS_REVIEW,
                pair.differences()
        );

        return pairRepository.save(entity)
                .doOnNext(saved -> log.debug("Сохранена пара дубликатов: {} <-> {} (score={})",
                        pair.testCaseAId(), pair.testCaseBId(), pair.similarityScore()));
    }

    /**
     * Массовое сохранение пар дубликатов с использованием UPSERT.
     * Если пара уже существует (в любом направлении), она обновляется.
     */
    public Flux<TestCasePair> saveAllPairs(
            List<DuplicatePair> pairs,
            UUID projectId,
            UUID sessionId) {

        return Flux.fromIterable(pairs)
                .flatMap(pair -> saveOrUpdatePair(pair, projectId, sessionId))
                .doOnNext(saved -> log.debug("Сохранена пара: {} <-> {}",
                        saved.getPrimaryTestCaseId(), saved.getPairedTestCaseId()));
    }

    /**
     * Сохраняет или обновляет пару дубликатов.
     * Проверяет существование пары в обоих направлениях.
     */
    private Mono<TestCasePair> saveOrUpdatePair(
            DuplicatePair pair,
            UUID projectId,
            UUID sessionId) {

        return pairRepository.findPairInAnyDirection(pair.testCaseAId(), pair.testCaseBId())
                .flatMap(existingPair -> {
                    // Пара существует - обновляем её
                    existingPair.setSimilarityScore((float) pair.similarityScore());
                    existingPair.setCategory(pair.category().name());
                    existingPair.setReason(String.join("; ", pair.matchReasons()));
                    existingPair.setRecommendedAction(
                            pair.recommendedAction() != null ? pair.recommendedAction().action().name() : ActionType.NEEDS_REVIEW.name());
                    existingPair.setScanSessionId(sessionId);
                    existingPair.setIsActive(true);
                    existingPair.setDifferencesList(pair.differences());
                    return pairRepository.save(existingPair);
                })
                .switchIfEmpty(Mono.defer(() -> {
                    // Пара не существует - создаём новую
                    TestCasePair entity = TestCasePair.createDuplicatePair(
                            pair.testCaseAId(),
                            pair.testCaseBId(),
                            projectId,
                            sessionId,
                            (float) pair.similarityScore(),
                            pair.category(),
                            String.join("; ", pair.matchReasons()),
                            pair.recommendedAction() != null ? pair.recommendedAction().action() : ActionType.NEEDS_REVIEW,
                            pair.differences()
                    );
                    return entityTemplate.insert(entity);
                }));
    }

    /**
     * Получает историю сканирований по проекту.
     */
    public Flux<DuplicateScanSession> getScanHistory(UUID projectId) {
        return sessionRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId);
    }

    /**
     * Получает сессию по ID.
     */
    public Mono<DuplicateScanSession> getSession(UUID sessionId) {
        return sessionRepository.findById(sessionId);
    }

    /**
     * Получает пары дубликатов по сессии.
     */
    public Flux<TestCasePair> getPairsBySession(UUID sessionId) {
        return pairRepository.findAllByScanSessionId(sessionId);
    }

    /**
     * Получает статистику по проекту.
     */
    public Mono<DuplicateScanSessionRepository.SessionStatistics> getProjectStatistics(UUID projectId) {
        return sessionRepository.getStatisticsByProjectId(projectId);
    }

    /**
     * Применяет действие MERGE - объединяет два тест-кейса.
     */
    @Transactional
    public Mono<TestCase> mergeTestCases(UUID primaryId, UUID duplicateId, String reason) {
        return testCaseRepository.findById(primaryId)
                .zipWith(testCaseRepository.findById(duplicateId))
                .flatMap(tuple -> {
                    TestCase primary = tuple.getT1();
                    TestCase duplicate = tuple.getT2();

                    // Объединяем информацию (добавляем описание дубликата к основному)
                    String mergedDescription = primary.getDescription();
                    if (duplicate.getDescription() != null && !duplicate.getDescription().isBlank()) {
                        mergedDescription = (mergedDescription != null ? mergedDescription + "\n\n" : "") +
                                "--- Объединено из " + duplicate.getTitle() + " ---\n" +
                                duplicate.getDescription();
                    }
                    primary.setDescription(mergedDescription);

                    // Деактивируем дубликат - помечаем как архивный
                    duplicate.setStatus(TestCaseStatus.ARCHIVED);

                    return testCaseRepository.save(primary)
                            .flatMap(p -> testCaseRepository.save(duplicate).thenReturn(p))
                            .doOnNext(p -> log.info("Тест-кейсы объединены: {} поглотил {}", primaryId, duplicateId));
                });
    }

    /**
     * Применяет действие DEPRECATE - помечает тест-кейс как устаревший.
     */
    public Mono<TestCase> deprecateTestCase(UUID testCaseId, String reason) {
        return testCaseRepository.findById(testCaseId)
                .flatMap(tc -> {
                    tc.setStatus(TestCaseStatus.ARCHIVED);
                    String currentDesc = tc.getDescription() != null ? tc.getDescription() : "";
                    tc.setDescription(currentDesc + "\n\n[DEPRECATED: " + reason + "]");
                    return testCaseRepository.save(tc);
                })
                .doOnNext(tc -> log.info("Тест-кейс {} помечен как устаревший", testCaseId));
    }

    /**
     * Применяет действие LINK_AS_RELATED - создаёт связь между тест-кейсами.
     */
    public Mono<TestCasePair> linkAsRelated(UUID primaryId, UUID relatedId, UUID projectId, String reason) {
        TestCasePair pair = TestCasePair.builder()
                .id(UUID.randomUUID())
                .primaryTestCaseId(primaryId)
                .pairedTestCaseId(relatedId)
                .projectId(projectId)
                .pairType(TestCasePair.PairType.SIMILAR.name())
                .reason(reason)
                .isActive(true)
                .createdAt(java.time.OffsetDateTime.now())
                .build();

        // Используем insert вместо save для новых сущностей
        return entityTemplate.insert(pair)
                .doOnNext(p -> log.info("Создана связь между тест-кейсами: {} <-> {}", primaryId, relatedId));
    }

    /**
     * Подсчитывает распределение по категориям.
     */
    public Mono<Map<String, Long>> countByCategory(List<DuplicatePair> pairs) {
        return Mono.just(pairs.stream()
                .collect(Collectors.groupingBy(
                        p -> p.category().name(),
                        Collectors.counting()
                )));
    }
}
