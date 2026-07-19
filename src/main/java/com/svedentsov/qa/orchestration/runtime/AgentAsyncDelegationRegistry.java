package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketException;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketFailureCode;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentDurableContextPacketSnapshot;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicReference;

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

    private final ConcurrentMap<UUID, Entry> entries = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, Sinks.One<String>> cancellationSignals = new ConcurrentHashMap<>();
    @Nullable
    private final AgentAsyncDelegationRepository delegationRepository;
    @Nullable
    private final AgentContextPacketService contextPacketService;
    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;
    private final int maxRunningPerParent;

    @Autowired
    public AgentAsyncDelegationRegistry(
        @Nullable AgentAsyncDelegationRepository delegationRepository,
        AgentContextPacketService contextPacketService,
        OrchestrationBackgroundProcessSupervisor backgroundSupervisor,
        OrchestrationTimeSource timeSource,
        OrchestrationIdSource idSource
    ) {
        this(
            DEFAULT_MAX_RUNNING_PER_PARENT,
            delegationRepository,
            contextPacketService,
            backgroundSupervisor,
            timeSource,
            idSource
        );
    }

    public AgentAsyncDelegationRegistry(
        int maxRunningPerParent,
        OrchestrationTimeSource timeSource,
        OrchestrationIdSource idSource
    ) {
        this(
            maxRunningPerParent,
            null,
            null,
            new OrchestrationBackgroundProcessSupervisor(),
            timeSource,
            idSource
        );
    }

    AgentAsyncDelegationRegistry(
        int maxRunningPerParent,
        @Nullable AgentAsyncDelegationRepository delegationRepository,
        OrchestrationTimeSource timeSource,
        OrchestrationIdSource idSource
    ) {
        this(
            maxRunningPerParent,
            delegationRepository,
            null,
            new OrchestrationBackgroundProcessSupervisor(),
            timeSource,
            idSource
        );
    }

    AgentAsyncDelegationRegistry(
        int maxRunningPerParent,
        @Nullable AgentAsyncDelegationRepository delegationRepository,
        @Nullable AgentContextPacketService contextPacketService,
        OrchestrationTimeSource timeSource,
        OrchestrationIdSource idSource
    ) {
        this(
            maxRunningPerParent,
            delegationRepository,
            contextPacketService,
            new OrchestrationBackgroundProcessSupervisor(),
            timeSource,
            idSource
        );
    }

    AgentAsyncDelegationRegistry(
        int maxRunningPerParent,
        @Nullable AgentAsyncDelegationRepository delegationRepository,
        @Nullable AgentContextPacketService contextPacketService,
        OrchestrationBackgroundProcessSupervisor backgroundSupervisor,
        OrchestrationTimeSource timeSource,
        OrchestrationIdSource idSource
    ) {
        this.maxRunningPerParent = Math.max(0, maxRunningPerParent);
        this.delegationRepository = delegationRepository;
        this.contextPacketService = contextPacketService;
        this.backgroundSupervisor = Objects.requireNonNull(backgroundSupervisor, "backgroundSupervisor");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
    }

    @EventListener(ApplicationReadyEvent.class)
    void recoverDurableAsyncDelegationsOnStartup() {
        if (delegationRepository == null) {
            return;
        }
        Mono<Void> recovery = delegationRepository.findRunningRestartCandidates()
            .concatMap(record -> {
                Entry entry = recoverAfterRestart(record);
                entries.put(entry.handleId(), entry);
                cancellationSignals.remove(entry.handleId());
                return persistRecord(entry).thenReturn(entry);
            })
            .then();
        backgroundSupervisor.launch("async-delegation-startup-recovery", recovery);
    }

    private Entry recoverAfterRestart(AgentAsyncDelegationRecord record) {
        Instant recoveredAt = now();
        Entry entry = record.toEntry(recoveredAt);
        AgentDurableContextPacketSnapshot snapshot = record.durableContextPacket();
        if (snapshot == null) {
            return entry.recoveredAfterRestart(
                AgentContextPacketFailureCode.CONTEXT_PACKET_MISSING.name(),
                recoveredAt
            );
        }
        if (contextPacketService == null) {
            return entry.recoveredAfterRestart(
                AgentContextPacketFailureCode.CONTEXT_PACKET_RECOVERY_UNAVAILABLE.name(),
                recoveredAt
            );
        }
        try {
            contextPacketService.verifyDurableSnapshot(snapshot);
            // A process restart has no authenticated RequestIdentity. Reusing the historical ACL
            // would expand authority if access was revoked, so recovery fails closed until a
            // user-authenticated resume path can revalidate the current ACL.
            return entry.recoveredAfterRestart(
                AgentContextPacketFailureCode.CONTEXT_PACKET_ACL_REVALIDATION_REQUIRED.name(),
                recoveredAt
            );
        } catch (AgentContextPacketException error) {
            return entry.recoveredAfterRestart(error.failureCode().name(), recoveredAt);
        }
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
        UUID handleId = Objects.requireNonNull(
            idSource.next("async-delegation-handle:" + parentExecutionId + ":" + childExecutionId),
            "generated handleId"
        );
        Instant now = now();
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
        Optional<Entry> result = update(
            handleId,
            current -> current.status() == Status.RUNNING ? current.complete(observation, now()) : current
        );
        result.filter(entry -> entry.status() != Status.RUNNING)
            .ifPresent(entry -> cancellationSignals.remove(entry.handleId()));
        return result;
    }

    /**
     * Фиксирует ошибку фонового дочернего запуска.
     */
    public Optional<Entry> fail(UUID handleId, AgentRuntimeObservation observation) {
        Optional<Entry> result = update(
            handleId,
            current -> current.status() == Status.RUNNING ? current.fail(observation, now()) : current
        );
        result.filter(entry -> entry.status() != Status.RUNNING)
            .ifPresent(entry -> cancellationSignals.remove(entry.handleId()));
        return result;
    }

    /**
     * Отменяет активную фоновую делегацию и отправляет сигнал дочерней агентской среде.
     */
    public Optional<Entry> cancel(UUID handleId, String reason) {
        Optional<Entry> result = update(
            handleId,
            current -> current.status() == Status.RUNNING ? current.cancel(preview(reason), now()) : current
        );
        result.filter(entry -> entry.status() == Status.CANCELLED)
            .ifPresent(entry -> emitCancellation(entry.handleId(), entry.failureReason()));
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
        return pruneTerminalBefore(now().minus(age));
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

    Mono<Void> persistBeforeBackgroundLaunch(Entry entry) {
        if (entry == null) {
            return Mono.error(new IllegalArgumentException("Background delegation entry is required"));
        }
        AgentAsyncDelegationRecord record = AgentAsyncDelegationRecord.from(entry);
        if (record.durableContextPacket() != null && delegationRepository == null) {
            return Mono.error(new AgentContextPacketException(
                AgentContextPacketFailureCode.CONTEXT_PACKET_RECOVERY_UNAVAILABLE,
                "Signed background ContextPacket cannot be durably persisted"
            ));
        }
        if (delegationRepository == null) {
            return Mono.empty();
        }
        return persistRecord(entry)
            .flatMap(updated -> updated != null && updated > 0
                ? Mono.empty()
                : Mono.error(new AgentContextPacketException(
                AgentContextPacketFailureCode.CONTEXT_PACKET_RECOVERY_UNAVAILABLE,
                "Signed background ContextPacket persistence returned no row"
            )));
    }

    public Mono<Entry> completePersisted(UUID handleId, AgentRuntimeObservation observation) {
        return Mono.justOrEmpty(complete(handleId, observation))
                .flatMap(entry -> persistRecord(entry).thenReturn(entry));
    }

    /**
     * Завершает только ещё выполняющуюся локальную работу. Пустой результат означает,
     * что отмена или другой терминальный переход уже победили гонку.
     */
    Mono<Entry> completeRunningPersisted(UUID handleId, AgentRuntimeObservation observation) {
        return Mono.justOrEmpty(transitionRunning(handleId, current -> current.complete(observation, now())))
                .flatMap(entry -> persistRecord(entry).thenReturn(entry));
    }

    public Mono<Entry> failPersisted(UUID handleId, AgentRuntimeObservation observation) {
        return Mono.justOrEmpty(fail(handleId, observation))
                .flatMap(entry -> persistRecord(entry).thenReturn(entry));
    }

    /** См. {@link #completeRunningPersisted(UUID, AgentRuntimeObservation)}. */
    Mono<Entry> failRunningPersisted(UUID handleId, AgentRuntimeObservation observation) {
        return Mono.justOrEmpty(transitionRunning(handleId, current -> current.fail(observation, now())))
                .flatMap(entry -> persistRecord(entry).thenReturn(entry));
    }

    public Mono<Entry> cancelPersisted(UUID handleId, String reason) {
        return Mono.justOrEmpty(cancel(handleId, reason))
                .flatMap(entry -> persistRecord(entry).thenReturn(entry));
    }

    public Flux<Entry> interruptAllPersisted(UUID parentExecutionId, UUID sessionId, String reason) {
        List<UUID> handles = entries.values().stream()
                .filter(entry -> entry.status() == Status.RUNNING)
                .filter(entry -> parentExecutionId == null || parentExecutionId.equals(entry.parentExecutionId()))
                .filter(entry -> matchesSession(entry, sessionId))
                .map(Entry::handleId)
                .toList();
        return Flux.fromIterable(handles).concatMap(handle -> cancelPersisted(handle, reason));
    }

    private Mono<Integer> persistRecord(Entry entry) {
        if (delegationRepository == null) {
            return Mono.just(0);
        }
        AgentAsyncDelegationRecord record = AgentAsyncDelegationRecord.from(entry);
        AgentDurableContextPacketSnapshot packet = record.durableContextPacket();
        if (packet != null) {
            return delegationRepository.upsertWithContextPacket(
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
                record.getUpdatedAt(),
                packet.canonicalJson(),
                packet.digest(),
                packet.keyId(),
                OffsetDateTime.ofInstant(packet.expiresAt(), java.time.ZoneOffset.UTC),
                packet.schemaVersion()
            );
        }
        return delegationRepository.upsert(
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
        );
    }

    private Optional<Entry> update(UUID handleId, java.util.function.Function<Entry, Entry> updater) {
        if (handleId == null) {
            return Optional.empty();
        }
        Entry updated = entries.computeIfPresent(handleId, (id, current) -> updater.apply(current));
        return Optional.ofNullable(updated);
    }

    private Optional<Entry> transitionRunning(
        UUID handleId,
        java.util.function.Function<Entry, Entry> transition
    ) {
        if (handleId == null) {
            return Optional.empty();
        }
        AtomicReference<Entry> transitioned = new AtomicReference<>();
        entries.computeIfPresent(handleId, (id, current) -> {
            if (current.status() != Status.RUNNING) {
                return current;
            }
            Entry next = transition.apply(current);
            transitioned.set(next);
            return next;
        });
        Entry entry = transitioned.get();
        if (entry != null && entry.status() != Status.RUNNING) {
            cancellationSignals.remove(entry.handleId());
        }
        return Optional.ofNullable(entry);
    }

    private long runningCount(UUID parentExecutionId) {
        return entries.values().stream()
            .filter(entry -> entry.status() == Status.RUNNING)
            .filter(entry -> parentExecutionId == null || parentExecutionId.equals(entry.parentExecutionId()))
            .count();
    }

    private Instant now() {
        return Objects.requireNonNull(timeSource.now(), "timeSource.now()");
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

        Entry complete(AgentRuntimeObservation observation, Instant updatedAt) {
            Status nextStatus = observation != null && observation.status() == AgentRuntimeObservation.Status.SUCCESS
                ? Status.SUCCEEDED
                : Status.FAILED;
            return withStatus(
                nextStatus,
                observation == null ? "" : preview(observation.summary()),
                nextStatus == Status.SUCCEEDED ? "" : observationStatus(observation),
                updatedAt
            );
        }

        Entry fail(AgentRuntimeObservation observation, Instant updatedAt) {
            return withStatus(
                Status.FAILED,
                observation == null ? "" : preview(observation.summary()),
                observationStatus(observation),
                updatedAt
            );
        }

        Entry cancel(String reason, Instant updatedAt) {
            return withStatus(
                Status.CANCELLED,
                resultSummaryPreview,
                reason == null ? "" : reason,
                updatedAt
            );
        }

        Entry recoveredAfterRestart(String failureCode, Instant updatedAt) {
            String code = failureCode == null || failureCode.isBlank()
                ? AgentContextPacketFailureCode.CONTEXT_PACKET_RECOVERY_UNAVAILABLE.name()
                : failureCode;
            return withStatus(Status.FAILED, RESTART_FAILURE_SUMMARY, code, updatedAt);
        }

        private Entry withStatus(
            Status nextStatus,
            String nextResultSummaryPreview,
            String nextFailureReason,
            Instant updatedAt
        ) {
            return new Entry(
                handleId,
                parentExecutionId,
                childExecutionId,
                target,
                subtaskPreview,
                nextStatus,
                createdAt,
                Objects.requireNonNull(updatedAt, "updatedAt"),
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
