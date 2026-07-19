package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/** Extends the exact fenced lease periodically and cancels work immediately when ownership is lost. */
@Service
public final class WorkspaceStepHeartbeat {

    private final WorkspaceExecutionRepository repository;

    WorkspaceStepHeartbeat(WorkspaceExecutionRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    public Mono<Instant> heartbeat(
            WorkspaceExecutionContracts.HeartbeatCommand command,
            Duration leaseTtl
    ) {
        return repository.heartbeat(Objects.requireNonNull(command, "command"), leaseTtl);
    }

    public <T> Mono<T> runWithPeriodicHeartbeat(
            WorkspaceExecutionContracts.HeartbeatCommand command,
            Duration interval,
            Duration leaseTtl,
            Mono<T> work
    ) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(work, "work");
        if (interval == null || interval.isNegative() || interval.isZero()
                || leaseTtl == null || leaseTtl.isNegative() || leaseTtl.isZero()
                || !interval.minus(leaseTtl).isNegative()) {
            return Mono.error(new WorkspaceExecutionException(
                    WorkspaceExecutionFailureCode.INVALID_COMMAND,
                    "Heartbeat interval must be positive and shorter than lease TTL"));
        }
        Mono<T> heartbeatGuard = Flux.interval(Duration.ZERO, interval)
                .concatMap(ignored -> heartbeat(command, leaseTtl), 1)
                .then(Mono.<T>never());
        return Mono.firstWithSignal(work, heartbeatGuard);
    }
}
