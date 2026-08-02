package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticStagePlanner.PlannedCall;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Run-local bounded queue with one active model call and hysteresis.
 */
public final class PushSemanticExecutionQueue {

    public static final int HIGH_WATERMARK = 1_000;
    public static final int LOW_WATERMARK = 500;
    public static final int MAX_CONCURRENCY = 1;

    private final Deque<PlannedCall> pending = new ArrayDeque<>();
    private PlannedCall active;
    private boolean paused;

    public synchronized QueueAdmission submit(List<PlannedCall> calls) {
        List<PlannedCall> requested = List.copyOf(
                Objects.requireNonNull(calls, "calls")
        );
        if (requested.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    "semantic queue calls must not contain null"
            );
        }
        if (paused) {
            return new QueueAdmission(
                    0,
                    requested,
                    snapshot()
            );
        }
        int capacity = HIGH_WATERMARK - pending.size();
        int accepted = Math.min(capacity, requested.size());
        for (int index = 0; index < accepted; index++) {
            pending.addLast(requested.get(index));
        }
        List<PlannedCall> deferred = new ArrayList<>(
                requested.subList(accepted, requested.size())
        );
        if (pending.size() >= HIGH_WATERMARK
                || !deferred.isEmpty()) {
            paused = true;
        }
        return new QueueAdmission(
                accepted,
                List.copyOf(deferred),
                snapshot()
        );
    }

    public synchronized Optional<PlannedCall> startNext() {
        if (active != null) {
            return Optional.empty();
        }
        active = pending.pollFirst();
        refreshPause();
        return Optional.ofNullable(active);
    }

    public synchronized void complete(UUID plannedCallId) {
        Objects.requireNonNull(plannedCallId, "plannedCallId");
        if (active == null
                || !active.plannedCallId().equals(plannedCallId)) {
            throw new IllegalArgumentException(
                    "semantic queue completion does not match active call"
            );
        }
        active = null;
        refreshPause();
    }

    public synchronized QueueSnapshot snapshot() {
        return new QueueSnapshot(
                pending.size(),
                active == null ? 0 : 1,
                paused
        );
    }

    private void refreshPause() {
        if (paused && pending.size() <= LOW_WATERMARK) {
            paused = false;
        }
    }

    public record QueueAdmission(
            int acceptedCalls,
            List<PlannedCall> deferredCalls,
            QueueSnapshot snapshot
    ) {

        public QueueAdmission {
            if (acceptedCalls < 0) {
                throw new IllegalArgumentException(
                        "acceptedCalls must be non-negative"
                );
            }
            deferredCalls = List.copyOf(deferredCalls);
            snapshot = Objects.requireNonNull(snapshot, "snapshot");
        }
    }

    public record QueueSnapshot(
            int pendingCalls,
            int activeCalls,
            boolean admissionPaused
    ) {

        public QueueSnapshot {
            if (pendingCalls < 0
                    || activeCalls < 0
                    || activeCalls > MAX_CONCURRENCY) {
                throw new IllegalArgumentException(
                        "semantic queue counters are invalid"
                );
            }
        }
    }
}
