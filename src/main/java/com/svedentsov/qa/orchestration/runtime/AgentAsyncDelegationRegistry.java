package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.lang.Nullable;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Реестр фоновых делегаций внутри текущего процесса приложения.
 *
 * <p>Реестр выдает дескриптор для фоновой дочерней агентской среды, хранит статус,
 * поддерживает отмену и фильтрацию по родителю/сессии. Данные находятся в
 * памяти процесса и не переживают рестарт JVM; промышленная устойчивость должна
 * обеспечиваться отдельным долговременным хранилищем или явным слоем сброса и восстановления.</p>
 */
@Service
public class AgentAsyncDelegationRegistry {

    private static final int DEFAULT_MAX_RUNNING_PER_PARENT = 4;
    private static final int SUMMARY_PREVIEW_LIMIT = 240;
    private static final String RESTART_FAILURE_SUMMARY = "Фоновая дочерняя задача не завершена из-за рестарта приложения.";
    private static final String RESTART_FAILURE_REASON = "Приложение было перезапущено до завершения фоновой дочерней задачи.";

    private final ConcurrentMap<UUID, Entry> entries = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, Sinks.One<String>> cancellationSignals = new ConcurrentHashMap<>();
    @Nullable
    private final AgentAsyncDelegationRepository delegationRepository;
    private final int maxRunningPerParent;

    public AgentAsyncDelegationRegistry() {
        this(DEFAULT_MAX_RUNNING_PER_PARENT, null);
    }

    @Autowired
    public AgentAsyncDelegationRegistry(@Nullable AgentAsyncDelegationRepository delegationRepository) {
        this(DEFAULT_MAX_RUNNING_PER_PARENT, delegationRepository);
    }

    public AgentAsyncDelegationRegistry(int maxRunningPerParent) {
        this(maxRunningPerParent, null);
    }

    AgentAsyncDelegationRegistry(
            int maxRunningPerParent,
            @Nullable AgentAsyncDelegationRepository delegationRepository
    ) {
        this.maxRunningPerParent = Math.max(0, maxRunningPerParent);
        this.delegationRepository = delegationRepository;
    }

    @EventListener(ApplicationReadyEvent.class)
    void recoverDurableAsyncDelegationsOnStartup() {
        if (delegationRepository == null) {
            return;
        }
        delegationRepository.findRunningRestartCandidates()
                .map(record -> record.toEntry().recoveredAfterRestart())
                .doOnNext(entry -> {
                    entries.put(entry.handleId(), entry);
                    cancellationSignals.remove(entry.handleId());
                    persist(entry);
                })
                .subscribe();
    }

    /**
     * Регистрирует новый фоновый дочерний запуск и применяет лимит активных
     * задач на родительскую агентскую среду.
     */
    public synchronized Registration register(
            UUID parentExecutionId,
            UUID childExecutionId,
            String target,
            String subtask,
            Map<String, Object> metadata
    ) {
        UUID handleId = UUID.randomUUID();
        Instant now = Instant.now();
        Map<String, Object> safeMetadata = safeMetadata(metadata);
        if (runningCount(parentExecutionId) >= maxRunningPerParent) {
            Entry rejected = new Entry(
                    handleId,
                    parentExecutionId,
                    childExecutionId,
                    target,
                    preview(subtask),
                    Status.REJECTED,
                    now,
                    now,
                    safeMetadata,
                    "",
                    "BACKGROUND_CAPACITY_EXCEEDED"
            );
            entries.put(handleId, rejected);
            persist(rejected);
            return new Registration(false, rejected, "BACKGROUND_CAPACITY_EXCEEDED");
        }
        cancellationSignals.put(handleId, Sinks.one());
        Entry running = new Entry(
                handleId,
                parentExecutionId,
                childExecutionId,
                target,
                preview(subtask),
                Status.RUNNING,
                now,
                now,
                safeMetadata,
                "",
                ""
        );
        entries.put(handleId, running);
        persist(running);
        return new Registration(true, running, "");
    }

    synchronized Registration register(
            UUID parentExecutionId,
            UUID childExecutionId,
            String target,
            String subtask,
            AgentBackgroundDelegationMetadataDetails metadata
    ) {
        return register(
                parentExecutionId,
                childExecutionId,
                target,
                subtask,
                metadata == null ? Map.of() : metadata.toMap()
        );
    }

    /**
     * Возвращает текущее состояние фоновой делегации по handle.
     */
    public Optional<Entry> find(UUID handleId) {
        return Optional.ofNullable(handleId == null ? null : entries.get(handleId));
    }

    /**
     * Возвращает все делегации родительской агентской среды без фильтра по сессии.
     */
    public List<Entry> listByParent(UUID parentExecutionId) {
        return listByParent(parentExecutionId, null);
    }

    /**
     * Возвращает делегации родителя с учетом session isolation.
     */
    public List<Entry> listByParent(UUID parentExecutionId, UUID sessionId) {
        return entries.values().stream()
                .filter(entry -> parentExecutionId == null || parentExecutionId.equals(entry.parentExecutionId()))
                .filter(entry -> matchesSession(entry, sessionId))
                .sorted(entryOrder())
                .toList();
    }

    /**
     * Завершает handle успешным или ошибочным статусом на основании наблюдения.
     */
    public Optional<Entry> complete(UUID handleId, AgentRuntimeObservation observation) {
        Optional<Entry> result = update(handleId, current -> current.status() == Status.RUNNING ? current.complete(observation) : current);
        result.filter(entry -> entry.status() != Status.RUNNING)
                .ifPresent(entry -> cancellationSignals.remove(entry.handleId()));
        result.ifPresent(this::persist);
        return result;
    }

    /**
     * Фиксирует ошибку фонового дочернего запуска.
     */
    public Optional<Entry> fail(UUID handleId, AgentRuntimeObservation observation) {
        Optional<Entry> result = update(handleId, current -> current.status() == Status.RUNNING ? current.fail(observation) : current);
        result.filter(entry -> entry.status() != Status.RUNNING)
                .ifPresent(entry -> cancellationSignals.remove(entry.handleId()));
        result.ifPresent(this::persist);
        return result;
    }

    /**
     * Отменяет активную фоновую делегацию и отправляет сигнал дочерней агентской среде.
     */
    public Optional<Entry> cancel(UUID handleId, String reason) {
        Optional<Entry> result = update(handleId, current -> current.status() == Status.RUNNING ? current.cancel(preview(reason)) : current);
        result.filter(entry -> entry.status() == Status.CANCELLED)
                .ifPresent(entry -> emitCancellation(entry.handleId(), entry.failureReason()));
        result.ifPresent(this::persist);
        return result;
    }

    /**
     * Прерывает все активные делегации родителя без фильтра по сессии.
     */
    public List<Entry> interruptAll(UUID parentExecutionId, String reason) {
        return interruptAll(parentExecutionId, null, reason);
    }

    /**
     * Прерывает активные делегации родителя в пределах конкретной сессии.
     */
    public List<Entry> interruptAll(UUID parentExecutionId, UUID sessionId, String reason) {
        return entries.values().stream()
                .filter(entry -> entry.status() == Status.RUNNING)
                .filter(entry -> parentExecutionId == null || parentExecutionId.equals(entry.parentExecutionId()))
                .filter(entry -> matchesSession(entry, sessionId))
                .map(entry -> cancel(entry.handleId(), reason).orElse(entry))
                .sorted(entryOrder())
                .toList();
    }

    /**
     * Удаляет завершенные фоновые handle-ы старше заданного возраста.
     *
     * <p>Активные {@code RUNNING} handle-ы никогда не удаляются этим методом: для них
     * сначала нужен явный результат, ошибка или отмена. Метод остается
     * обработчиком удержания в памяти; устойчивое восстановление после рестарта должно быть
     * отдельным слоем хранения.</p>
     */
    public int pruneTerminalOlderThan(Duration age) {
        if (age == null || age.isNegative()) {
            return 0;
        }
        return pruneTerminalBefore(Instant.now().minus(age));
    }

    synchronized int pruneTerminalBefore(Instant cutoff) {
        if (cutoff == null) {
            return 0;
        }
        List<UUID> expiredHandleIds = entries.values().stream()
                .filter(entry -> isTerminal(entry.status()))
                .filter(entry -> entry.updatedAt().isBefore(cutoff))
                .map(Entry::handleId)
                .toList();
        expiredHandleIds.forEach(handleId -> {
            entries.remove(handleId);
            cancellationSignals.remove(handleId);
        });
        return expiredHandleIds.size();
    }

    private Comparator<Entry> entryOrder() {
        return Comparator
                .comparing(Entry::createdAt)
                .thenComparingInt(entry -> entry.status() == Status.RUNNING ? 0 : 1)
                .thenComparing(Entry::handleId);
    }

    /**
     * Возвращает сигнал отмены, который дочерняя агентская среда может использовать для
     * корректного прекращения работы.
     */
    public Mono<Void> cancelSignal(UUID handleId) {
        if (handleId == null) {
            return Mono.never();
        }
        Sinks.One<String> signal = cancellationSignals.get(handleId);
        if (signal != null) {
            return signal.asMono().then();
        }
        Entry entry = entries.get(handleId);
        return entry != null && entry.status() == Status.CANCELLED ? Mono.empty() : Mono.never();
    }

    private void emitCancellation(UUID handleId, String reason) {
        Sinks.One<String> signal = cancellationSignals.get(handleId);
        if (signal != null) {
            signal.tryEmitValue(reason == null || reason.isBlank() ? "cancelled" : reason);
        }
    }

    private void persist(Entry entry) {
        if (delegationRepository == null || entry == null) {
            return;
        }
        AgentAsyncDelegationRecord record = AgentAsyncDelegationRecord.from(entry);
        delegationRepository.upsert(
                        record.getHandleId(),
                        record.getParentExecutionId(),
                        record.getChildExecutionId(),
                        record.getSessionId(),
                        record.getTarget(),
                        record.getSubtaskPreview(),
                        record.getStatus(),
                        record.getResultSummaryPreview(),
                        record.getFailureReason(),
                        record.getCreatedAt(),
                        record.getUpdatedAt()
                )
                .subscribe();
    }

    private Optional<Entry> update(UUID handleId, java.util.function.Function<Entry, Entry> updater) {
        if (handleId == null) {
            return Optional.empty();
        }
        Entry updated = entries.computeIfPresent(handleId, (id, current) -> updater.apply(current));
        return Optional.ofNullable(updated);
    }

    private long runningCount(UUID parentExecutionId) {
        return entries.values().stream()
                .filter(entry -> entry.status() == Status.RUNNING)
                .filter(entry -> parentExecutionId == null || parentExecutionId.equals(entry.parentExecutionId()))
                .count();
    }

    private boolean isTerminal(Status status) {
        return status == Status.SUCCEEDED
                || status == Status.FAILED
                || status == Status.CANCELLED
                || status == Status.REJECTED;
    }

    private boolean matchesSession(Entry entry, UUID sessionId) {
        if (sessionId == null) {
            return true;
        }
        if (entry == null || entry.metadata() == null) {
            return false;
        }
        Object rawSessionId = entry.metadata().get("sessionId");
        return sessionId.toString().equals(AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(rawSessionId));
    }

    private Map<String, Object> safeMetadata(Map<String, Object> metadata) {
        Map<String, Object> safe = new LinkedHashMap<>();
        if (metadata != null) {
            metadata.forEach((key, value) -> {
                if (key != null && value != null) {
                    safe.put(key, value);
                }
            });
        }
        safe.put("rawPromptIncluded", false);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(AgentRuntimeRedactor.redactMap(safe));
    }

    private static String preview(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String safe = AgentRuntimeRedactor.redactText(value);
        if (safe.isBlank()) {
            return "";
        }
        return safe.length() <= SUMMARY_PREVIEW_LIMIT ? safe : safe.substring(0, SUMMARY_PREVIEW_LIMIT) + "...";
    }

    /**
     * Жизненный цикл фонового дочернего запуска.
     */
    public enum Status {
        RUNNING,
        SUCCEEDED,
        FAILED,
        CANCELLED,
        REJECTED
    }

    /**
     * Результат попытки регистрации фоновой делегации.
     */
    public record Registration(
            boolean accepted,
            Entry entry,
            String rejectionReason
    ) {
    }

    /**
     * Снимок состояния фоновой делегации, безопасный для трассы и API.
     */
    public record Entry(
            UUID handleId,
            UUID parentExecutionId,
            UUID childExecutionId,
            String target,
            String subtaskPreview,
            Status status,
            Instant createdAt,
            Instant updatedAt,
            Map<String, Object> metadata,
            String resultSummaryPreview,
            String failureReason
    ) {

        public Entry {
            target = AgentRuntimeTraceTarget.safe(target);
            subtaskPreview = preview(subtaskPreview);
            metadata = AgentRuntimeImmutableMaps.copyNestedNullableValues(AgentRuntimeRedactor.redactMap(metadata));
            resultSummaryPreview = preview(resultSummaryPreview);
            failureReason = preview(failureReason);
        }

        Entry complete(AgentRuntimeObservation observation) {
            Status nextStatus = observation != null && observation.status() == AgentRuntimeObservation.Status.SUCCESS
                    ? Status.SUCCEEDED
                    : Status.FAILED;
            return withStatus(
                    nextStatus,
                    observation == null ? "" : preview(observation.summary()),
                    nextStatus == Status.SUCCEEDED ? "" : observationStatus(observation)
            );
        }

        Entry fail(AgentRuntimeObservation observation) {
            return withStatus(
                    Status.FAILED,
                    observation == null ? "" : preview(observation.summary()),
                    observationStatus(observation)
            );
        }

        Entry cancel(String reason) {
            return withStatus(Status.CANCELLED, resultSummaryPreview, reason == null ? "" : reason);
        }

        Entry recoveredAfterRestart() {
            return withStatus(Status.FAILED, RESTART_FAILURE_SUMMARY, RESTART_FAILURE_REASON);
        }

        private Entry withStatus(Status nextStatus, String nextResultSummaryPreview, String nextFailureReason) {
            return new Entry(
                    handleId,
                    parentExecutionId,
                    childExecutionId,
                    target,
                    subtaskPreview,
                    nextStatus,
                    createdAt,
                    Instant.now(),
                    metadata,
                    nextResultSummaryPreview == null ? "" : nextResultSummaryPreview,
                    nextFailureReason == null ? "" : nextFailureReason
            );
        }

        private static String observationStatus(AgentRuntimeObservation observation) {
            return observation == null || observation.status() == null ? "UNKNOWN" : observation.status().name();
        }
    }
}
