package com.example.ragollama.tms.agent.application.service;

import com.example.ragollama.tms.agent.domain.entity.AgentActivityLog;
import com.example.ragollama.tms.agent.domain.repository.AgentActivityLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * Сервис для управления активностью агентов.
 * Отслеживает текущую активность агентов в реальном времени.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AgentActivityService {

    private final AgentActivityLogRepository repository;

    /**
     * Таймаут для определения неактивной сессии (5 минут).
     */
    private static final int HEARTBEAT_TIMEOUT_SECONDS = 300;

    /**
     * Начать активность агента.
     *
     * @param agentName    имя агента
     * @param testCaseId   ID тест-кейса (опционально)
     * @param projectId    ID проекта (опционально)
     * @param activityType тип активности
     * @param details      дополнительные детали
     * @return созданная запись активности
     */
    public Mono<AgentActivityLog> startActivity(
            String agentName,
            UUID testCaseId,
            UUID projectId,
            AgentActivityLog.ActivityType activityType,
            Map<String, Object> details) {

        log.debug("Starting activity for agent {}: {}", agentName, activityType);

        // Завершаем предыдущую активную сессию агента для этого тест-кейса
        return endExistingActivity(agentName, testCaseId, projectId)
                .then(Mono.defer(() -> {
                    OffsetDateTime now = OffsetDateTime.now();
                    AgentActivityLog activity = AgentActivityLog.builder()
                            .id(UUID.randomUUID())
                            .agentName(agentName)
                            .testCaseId(testCaseId)
                            .projectId(projectId)
                            .activityType(activityType.name())
                            .details(details)
                            .status(AgentActivityLog.Status.ACTIVE.name())
                            .startedAt(now)
                            .lastHeartbeat(now)
                            .build();

                    return repository.save(activity)
                            .doOnNext(saved -> log.info("Activity started: agent={}, type={}, testCaseId={}",
                                    agentName, activityType, testCaseId));
                }));
    }

    /**
     * Обновить heartbeat активности.
     *
     * @param activityId ID активности
     * @return обновленная запись
     */
    public Mono<AgentActivityLog> updateHeartbeat(UUID activityId) {
        return repository.findById(activityId)
                .flatMap(activity -> {
                    if (activity.getStatus().equals(AgentActivityLog.Status.ACTIVE.name())) {
                        activity.setLastHeartbeat(OffsetDateTime.now());
                        return repository.save(activity);
                    }
                    return Mono.just(activity);
                })
                .doOnNext(a -> log.trace("Heartbeat updated for activity: {}", activityId));
    }

    /**
     * Завершить активность.
     *
     * @param activityId ID активности
     * @return завершенная запись
     */
    public Mono<AgentActivityLog> endActivity(UUID activityId) {
        return updateStatus(activityId, AgentActivityLog.Status.DISCONNECTED);
    }

    /**
     * Завершить активность по агенту и тест-кейсу.
     */
    public Mono<Void> endActivityByAgentAndTestCase(String agentName, UUID testCaseId) {
        return repository.findByAgentNameAndTestCaseIdAndStatus(
                        agentName, testCaseId, AgentActivityLog.Status.ACTIVE.name())
                .flatMap(activity -> {
                    activity.setStatus(AgentActivityLog.Status.DISCONNECTED.name());
                    return repository.save(activity);
                })
                .then();
    }

    /**
     * Получить все активные сессии.
     */
    public Flux<AgentActivityLog> getActiveActivities() {
        return repository.findByStatus(AgentActivityLog.Status.ACTIVE.name());
    }

    /**
     * Получить активные сессии для тест-кейса.
     */
    public Flux<AgentActivityLog> getActiveActivitiesForTestCase(UUID testCaseId) {
        return repository.findByTestCaseIdAndStatus(testCaseId, AgentActivityLog.Status.ACTIVE.name());
    }

    /**
     * Получить активные сессии для проекта.
     */
    public Flux<AgentActivityLog> getActiveActivitiesForProject(UUID projectId) {
        return repository.findByProjectIdAndStatus(projectId, AgentActivityLog.Status.ACTIVE.name());
    }

    /**
     * Получить активные сессии агента.
     */
    public Flux<AgentActivityLog> getActiveActivitiesForAgent(String agentName) {
        return repository.findByAgentNameAndStatus(agentName, AgentActivityLog.Status.ACTIVE.name());
    }

    /**
     * Подсчитать активные сессии для тест-кейса.
     */
    public Mono<Long> countActiveForTestCase(UUID testCaseId) {
        return repository.countByTestCaseIdAndStatus(testCaseId, AgentActivityLog.Status.ACTIVE.name());
    }

    /**
     * Подсчитать активные сессии для проекта.
     */
    public Mono<Long> countActiveForProject(UUID projectId) {
        return repository.countByProjectIdAndStatus(projectId, AgentActivityLog.Status.ACTIVE.name());
    }

    /**
     * Очистка устаревших сессий (выполняется по расписанию).
     */
    @Scheduled(fixedRate = 60000) // каждую минуту
    public Mono<Long> cleanupStaleActivities() {
        OffsetDateTime threshold = OffsetDateTime.now().minusSeconds(HEARTBEAT_TIMEOUT_SECONDS);

        return repository.findByStatusAndLastHeartbeatLessThan(
                        AgentActivityLog.Status.ACTIVE.name(), threshold)
                .flatMap(activity -> {
                    activity.setStatus(AgentActivityLog.Status.DISCONNECTED.name());
                    return repository.save(activity);
                })
                .count()
                .doOnNext(count -> {
                    if (count > 0) {
                        log.info("Cleaned up {} stale activity sessions", count);
                    }
                });
    }

    /**
     * Удалить старые отключенные сессии (старше 24 часов).
     */
    @Scheduled(fixedRate = 3600000) // каждый час
    public Mono<Long> deleteOldDisconnectedSessions() {
        OffsetDateTime threshold = OffsetDateTime.now().minusHours(24);

        return repository.deleteByStatusAndLastHeartbeatLessThan(
                        AgentActivityLog.Status.DISCONNECTED.name(), threshold)
                .doOnNext(count -> {
                    if (count > 0) {
                        log.debug("Deleted {} old disconnected sessions", count);
                    }
                });
    }

    // ==================== Private Methods ====================

    private Mono<AgentActivityLog> updateStatus(UUID activityId, AgentActivityLog.Status status) {
        return repository.findById(activityId)
                .flatMap(activity -> {
                    activity.setStatus(status.name());
                    activity.setLastHeartbeat(OffsetDateTime.now());
                    return repository.save(activity);
                })
                .doOnNext(a -> log.debug("Activity {} status changed to {}", activityId, status));
    }

    private Mono<Void> endExistingActivity(String agentName, UUID testCaseId, UUID projectId) {
        // Если указан тест-кейс, завершаем активность для него
        if (testCaseId != null) {
            return repository.findByAgentNameAndTestCaseIdAndStatus(
                            agentName, testCaseId, AgentActivityLog.Status.ACTIVE.name())
                    .flatMap(activity -> {
                        activity.setStatus(AgentActivityLog.Status.DISCONNECTED.name());
                        return repository.save(activity);
                    })
                    .then();
        }
        // Если указан только проект, завершаем активность для проекта
        if (projectId != null) {
            return repository.findByAgentNameAndProjectIdAndStatus(
                            agentName, projectId, AgentActivityLog.Status.ACTIVE.name())
                    .flatMap(activity -> {
                        activity.setStatus(AgentActivityLog.Status.DISCONNECTED.name());
                        return repository.save(activity);
                    })
                    .then();
        }
        return Mono.empty();
    }
}
