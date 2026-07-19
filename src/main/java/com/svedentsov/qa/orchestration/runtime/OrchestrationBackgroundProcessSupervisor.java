package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Mono;
import reactor.util.context.ContextView;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Explicit subscription boundary for work that cannot be composed with a caller
 * because the caller has already been cancelled or is an imperative framework callback.
 */
@Slf4j
@Component
public class OrchestrationBackgroundProcessSupervisor implements BackgroundTaskSupervisor {

    private static final int MAX_RETAINED = 1_000;
    private final ConcurrentMap<UUID, ProcessRecord> processes = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, ProcessSubscription> subscriptions = new ConcurrentHashMap<>();

    @Override
    public UUID launch(String operation, Mono<Void> work) {
        return launch(operation, work, null);
    }

    @Override
    public <T> T await(String operation, Mono<T> work, Duration timeout) {
        String safeOperation = operation == null || operation.isBlank()
                ? "orchestration-awaited-work"
                : operation.trim();
        Duration safeTimeout = timeout == null || timeout.isNegative() || timeout.isZero()
                ? Duration.ofSeconds(30)
                : timeout;
        return Mono.defer(() -> work == null ? Mono.empty() : work)
                .timeout(safeTimeout)
                .doOnError(error -> log.warn("Awaited orchestration work {} failed: {}",
                        safeOperation, AgentRuntimeLogSanitizer.errorSummary(error)))
                .block(safeTimeout.plusMillis(100));
    }

    public UUID launch(String operation, Mono<Void> work, ContextView contextView) {
        UUID handleId = UUID.randomUUID();
        String safeOperation = operation == null || operation.isBlank() ? "orchestration-background" : operation.trim();
        processes.put(handleId, new ProcessRecord(handleId, safeOperation, ProcessStatus.RUNNING, Instant.now(), null, ""));
        ProcessSubscription subscription = new ProcessSubscription();
        subscriptions.put(handleId, subscription);
        Mono<Void> supervised = Mono.defer(() -> work == null ? Mono.empty() : work);
        if (contextView != null) {
            supervised = supervised.contextWrite(context -> context.putAll(contextView));
        }
        subscription.setDelegate(supervised.subscribe(
                ignored -> {
                },
                error -> terminal(handleId, ProcessStatus.FAILED, AgentRuntimeLogSanitizer.errorSummary(error)),
                () -> terminal(handleId, ProcessStatus.SUCCEEDED, "")
        ));
        trim();
        return handleId;
    }

    @Override
    public boolean cancel(UUID handleId) {
        if (handleId == null) {
            return false;
        }
        ProcessSubscription subscription = subscriptions.remove(handleId);
        if (subscription == null || !subscription.cancel()) {
            return false;
        }
        terminal(handleId, ProcessStatus.CANCELLED, "");
        return true;
    }

    public ProcessRecord get(UUID handleId) {
        return handleId == null ? null : processes.get(handleId);
    }

    public Map<UUID, ProcessRecord> snapshot() {
        return Map.copyOf(processes);
    }

    private void terminal(UUID handleId, ProcessStatus status, String safeFailureSummary) {
        ProcessSubscription subscription = subscriptions.remove(handleId);
        if (subscription != null) {
            subscription.complete();
        }
        AtomicBoolean changed = new AtomicBoolean();
        processes.computeIfPresent(handleId, (ignored, current) -> {
            if (current.status() != ProcessStatus.RUNNING) {
                return current;
            }
            changed.set(true);
            return new ProcessRecord(
                    current.handleId(), current.operation(), status, current.startedAt(), Instant.now(), safeFailureSummary);
        });
        if (changed.get() && status == ProcessStatus.FAILED) {
            log.warn("Supervised orchestration background process {} ({}) failed: {}", handleId,
                    processes.get(handleId) == null ? "unknown" : processes.get(handleId).operation(), safeFailureSummary);
        }
    }

    private void trim() {
        if (processes.size() <= MAX_RETAINED) {
            return;
        }
        processes.values().stream()
                .filter(record -> record.status() != ProcessStatus.RUNNING)
                .sorted(Comparator.comparing(ProcessRecord::startedAt))
                .limit(processes.size() - MAX_RETAINED)
                .map(ProcessRecord::handleId)
                .forEach(processes::remove);
    }

    public enum ProcessStatus { RUNNING, SUCCEEDED, FAILED, CANCELLED }

    public record ProcessRecord(
            UUID handleId,
            String operation,
            ProcessStatus status,
            Instant startedAt,
            Instant finishedAt,
            String failure
    ) {
    }

    private static final class ProcessSubscription {

        private final AtomicReference<Disposable> delegate = new AtomicReference<>();
        private final AtomicBoolean closed = new AtomicBoolean();

        void setDelegate(Disposable value) {
            if (!delegate.compareAndSet(null, value)) {
                value.dispose();
                return;
            }
            if (closed.get()) {
                Disposable current = delegate.getAndSet(null);
                if (current != null) {
                    current.dispose();
                }
            }
        }

        boolean cancel() {
            if (!closed.compareAndSet(false, true)) {
                return false;
            }
            Disposable current = delegate.getAndSet(null);
            if (current != null) {
                current.dispose();
            }
            return true;
        }

        void complete() {
            closed.set(true);
        }
    }
}
