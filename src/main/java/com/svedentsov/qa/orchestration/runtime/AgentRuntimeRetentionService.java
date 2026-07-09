package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardService;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * Выполняет явную очистку устаревших сохраненных данных агентской среды.
 *
 * <p>Сервис отделяет maintenance-логику от выполнения агента: активные задачи,
 * recoverable-сессии и ожидающие восстановления состояния не удаляются, а
 * просроченные аренды сначала возвращаются через штатный возврат задач доски.</p>
 */
@Service
@RequiredArgsConstructor
public class AgentRuntimeRetentionService {

    private final AgentTaskBoardService taskBoardService;
    private final AgentRuntimeTrajectoryRepository trajectoryRepository;
    private final AgentSessionLifecycleRepository lifecycleRepository;
    private final AgentAsyncDelegationRepository asyncDelegationRepository;

    public Mono<AgentRuntimeRetentionResult> prune(
            Duration trajectoryTtl,
            Duration lifecycleTtl,
            Instant now
    ) {
        return prune(trajectoryTtl, lifecycleTtl, lifecycleTtl, now);
    }

    public Mono<AgentRuntimeRetentionResult> prune(
            Duration trajectoryTtl,
            Duration lifecycleTtl,
            Duration asyncDelegationTtl,
            Instant now
    ) {
        return Mono.defer(() -> {
            Instant effectiveNow = now == null ? Instant.now() : now;
            Duration effectiveTrajectoryTtl = requirePositive(trajectoryTtl, "TTL траекторий");
            Duration effectiveLifecycleTtl = requirePositive(lifecycleTtl, "TTL lifecycle-записей");
            Duration effectiveAsyncDelegationTtl = requirePositive(asyncDelegationTtl, "TTL фоновых делегаций");
            Instant trajectoryCutoff = effectiveNow.minus(effectiveTrajectoryTtl);
            OffsetDateTime lifecycleCutoff = OffsetDateTime.ofInstant(effectiveNow.minus(effectiveLifecycleTtl), ZoneOffset.UTC);
            OffsetDateTime asyncDelegationCutoff = OffsetDateTime.ofInstant(
                    effectiveNow.minus(effectiveAsyncDelegationTtl),
                    ZoneOffset.UTC
            );

            Mono<Integer> reclaimedLeases = taskBoardService.reclaimStaleLeases(effectiveNow).count().map(Long::intValue);
            Mono<Integer> deletedTrajectories = trajectoryRepository.deleteByCreatedAtBefore(trajectoryCutoff);
            Mono<Integer> deletedLifecycleRecords = lifecycleRepository.deleteTerminalBefore(lifecycleCutoff);
            Mono<Integer> deletedAsyncDelegationRecords = asyncDelegationRepository.deleteTerminalBefore(asyncDelegationCutoff);

            return Mono.zip(reclaimedLeases, deletedTrajectories, deletedLifecycleRecords, deletedAsyncDelegationRecords)
                    .map(tuple -> new AgentRuntimeRetentionResult(
                            tuple.getT1(),
                            tuple.getT2(),
                            tuple.getT3(),
                            tuple.getT4(),
                            trajectoryCutoff,
                            lifecycleCutoff.toInstant(),
                            asyncDelegationCutoff.toInstant(),
                            effectiveNow
                    ));
        });
    }

    private Duration requirePositive(Duration ttl, String label) {
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException(label + " должен быть положительным");
        }
        return ttl;
    }

    /**
     * Хранит компактный набор данных Agent Runtime Retention Result, передаваемый внутри контура agent runtime.
     */
    public record AgentRuntimeRetentionResult(
            int reclaimedTaskLeases,
            int deletedTrajectories,
            int deletedLifecycleRecords,
            int deletedAsyncDelegationRecords,
            Instant trajectoryCutoff,
            Instant lifecycleCutoff,
            Instant asyncDelegationCutoff,
            Instant prunedAt
    ) {
    }
}
