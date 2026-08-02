package com.svedentsov.qa.pushquality.application;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Process-local runtime/model circuit with scoped attempt-bound permits.
 *
 * <p>A permit is acquired only after its stage attempt is durably running.
 * Completion is idempotent and terminal, so success/error/cancel cleanup may
 * safely race. Opportunistic bounded sweeping releases permits orphaned by a
 * live worker path; a process restart drops all process-local state.</p>
 */
@Component
public final class PushSemanticCircuitBreaker {

    public static final int FAILURE_THRESHOLD = 5;
    public static final Duration FAILURE_WINDOW =
            Duration.ofSeconds(60);
    public static final Duration OPEN_DURATION =
            Duration.ofMinutes(2);
    public static final Duration PERMIT_TTL = Duration.ofMinutes(35);
    public static final Duration TERMINAL_RECEIPT_RETENTION =
            Duration.ofHours(2);
    public static final int MAX_SWEEP_BATCH = 256;
    private static final int ACQUIRE_SWEEP_BATCH = 64;
    private static final int MAX_TERMINAL_RECEIPTS = 10_000;

    private final Map<CircuitKey, MutableCircuit> circuits =
            new HashMap<>();
    private final Map<UUID, CircuitPermit> activePermits =
            new HashMap<>();
    private final NavigableSet<CircuitPermit> permitsByExpiry =
            new TreeSet<>(Comparator
                    .comparing(CircuitPermit::expiresAt)
                    .thenComparing(CircuitPermit::attemptId));
    private final LinkedHashMap<UUID, StoredCompletion>
            terminalReceipts = new LinkedHashMap<>();

    public synchronized PermitDecision acquire(
            CircuitKey key,
            UUID attemptId,
            Instant now
    ) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(attemptId, "attemptId");
        Objects.requireNonNull(now, "now");
        abandonExpiredHalfOpenProbe(key, now);
        abandonExpiredInternal(now, ACQUIRE_SWEEP_BATCH);
        pruneTerminalReceipts(now);

        StoredCompletion terminal = terminalReceipts.get(attemptId);
        if (terminal != null) {
            requireKey(key, terminal.permit());
            return PermitDecision.replay(
                    snapshot(requiredCircuit(key))
            );
        }
        CircuitPermit active = activePermits.get(attemptId);
        if (active != null) {
            requireKey(key, active);
            return PermitDecision.replay(
                    snapshot(requiredCircuit(key))
            );
        }

        MutableCircuit circuit = circuits.computeIfAbsent(
                key,
                ignored -> new MutableCircuit()
        );
        trimFailures(circuit, now);
        if (circuit.state == CircuitState.OPEN) {
            if (now.isBefore(circuit.openUntil)) {
                return PermitDecision.rejected(snapshot(circuit));
            }
            circuit.state = CircuitState.HALF_OPEN;
            circuit.openUntil = null;
            circuit.halfOpenProbeAttemptId = null;
        }
        if (circuit.state == CircuitState.HALF_OPEN) {
            if (circuit.halfOpenProbeAttemptId != null) {
                return PermitDecision.rejected(snapshot(circuit));
            }
        }
        CircuitPermit permit = new CircuitPermit(
                attemptId,
                key,
                circuit.state,
                now,
                now.plus(PERMIT_TTL)
        );
        activePermits.put(attemptId, permit);
        if (!permitsByExpiry.add(permit)) {
            activePermits.remove(attemptId);
            throw new IllegalStateException(
                    "semantic circuit expiry index collision"
            );
        }
        circuit.activePermits++;
        if (permit.acquiredState() == CircuitState.HALF_OPEN) {
            circuit.halfOpenProbeAttemptId = attemptId;
        }
        return PermitDecision.permitted(
                permit,
                snapshot(circuit)
        );
    }

    public synchronized PermitCompletion complete(
            CircuitPermit permit,
            PermitOutcome outcome,
            Instant now
    ) {
        Objects.requireNonNull(permit, "permit");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(now, "now");
        pruneTerminalReceipts(now);
        StoredCompletion terminal = terminalReceipts.get(
                permit.attemptId()
        );
        if (terminal != null) {
            requireSamePermit(permit, terminal.permit());
            return completion(terminal, true);
        }

        CircuitPermit active = activePermits.get(permit.attemptId());
        requireSamePermit(permit, active);
        MutableCircuit circuit = requiredCircuit(permit.key());
        requireOutcomeBinding(circuit, permit);
        if (circuit.activePermits < 1
                || !permitsByExpiry.remove(active)) {
            throw new IllegalStateException(
                    "semantic circuit permit indexes diverged"
            );
        }
        activePermits.remove(permit.attemptId());
        circuit.activePermits--;
        Instant completedAt = now.isBefore(permit.acquiredAt())
                ? permit.acquiredAt()
                : now;
        applyOutcome(circuit, permit, outcome, completedAt);
        StoredCompletion stored = new StoredCompletion(
                permit,
                outcome,
                completedAt,
                snapshot(circuit)
        );
        ensureTerminalCapacity();
        terminalReceipts.put(permit.attemptId(), stored);
        return completion(stored, false);
    }

    public PermitCompletion recordSuccess(
            CircuitPermit permit,
            Instant now
    ) {
        return complete(permit, PermitOutcome.SUCCESS, now);
    }

    public PermitCompletion recordRuntimeFailure(
            CircuitPermit permit,
            Instant now
    ) {
        return complete(permit, PermitOutcome.FAILURE, now);
    }

    public PermitCompletion abandon(
            CircuitPermit permit,
            Instant now
    ) {
        return complete(permit, PermitOutcome.ABANDONED, now);
    }

    public synchronized SweepResult abandonExpired(
            Instant now,
            int limit
    ) {
        Objects.requireNonNull(now, "now");
        if (limit < 1 || limit > MAX_SWEEP_BATCH) {
            throw new IllegalArgumentException(
                    "semantic circuit sweep limit is invalid"
            );
        }
        int abandoned = abandonExpiredInternal(now, limit);
        return new SweepResult(
                abandoned,
                abandoned,
                activePermits.size()
        );
    }

    public synchronized CircuitSnapshot snapshot(CircuitKey key) {
        Objects.requireNonNull(key, "key");
        MutableCircuit circuit = circuits.get(key);
        return circuit == null
                ? new CircuitSnapshot(
                CircuitState.CLOSED,
                0,
                null,
                false,
                0
        )
                : snapshot(circuit);
    }

    public synchronized int activePermitCount() {
        return activePermits.size();
    }

    public synchronized int activePermitCount(CircuitKey key) {
        Objects.requireNonNull(key, "key");
        MutableCircuit circuit = circuits.get(key);
        return circuit == null ? 0 : circuit.activePermits;
    }

    public synchronized int terminalReceiptCount() {
        return terminalReceipts.size();
    }

    private int abandonExpiredInternal(Instant now, int limit) {
        int abandoned = 0;
        while (abandoned < limit && !permitsByExpiry.isEmpty()) {
            CircuitPermit permit = permitsByExpiry.first();
            if (permit.expiresAt().isAfter(now)) {
                break;
            }
            complete(permit, PermitOutcome.ABANDONED, now);
            abandoned++;
        }
        return abandoned;
    }

    private void abandonExpiredHalfOpenProbe(
            CircuitKey key,
            Instant now
    ) {
        MutableCircuit circuit = circuits.get(key);
        if (circuit == null
                || circuit.state != CircuitState.HALF_OPEN
                || circuit.halfOpenProbeAttemptId == null) {
            return;
        }
        CircuitPermit probe = activePermits.get(
                circuit.halfOpenProbeAttemptId
        );
        if (probe == null || probe.acquiredState() != CircuitState.HALF_OPEN) {
            throw new IllegalStateException(
                    "semantic half-open probe indexes diverged"
            );
        }
        if (!probe.expiresAt().isAfter(now)) {
            complete(probe, PermitOutcome.ABANDONED, now);
        }
    }

    private static void applyOutcome(
            MutableCircuit circuit,
            CircuitPermit permit,
            PermitOutcome outcome,
            Instant now
    ) {
        switch (outcome) {
            case SUCCESS -> applySuccess(circuit, permit);
            case FAILURE -> applyFailure(circuit, permit, now);
            case ABANDONED -> applyAbandoned(circuit, permit);
        }
    }

    private static void requireOutcomeBinding(
            MutableCircuit circuit,
            CircuitPermit permit
    ) {
        if (permit.acquiredState() == CircuitState.HALF_OPEN
                && !permit.attemptId().equals(
                circuit.halfOpenProbeAttemptId
        )) {
            throw new IllegalStateException(
                    "semantic half-open probe identity diverged"
            );
        }
    }

    private static void applySuccess(
            MutableCircuit circuit,
            CircuitPermit permit
    ) {
        if (permit.acquiredState() == CircuitState.HALF_OPEN) {
            circuit.failures.clear();
            circuit.state = CircuitState.CLOSED;
            circuit.openUntil = null;
            circuit.halfOpenProbeAttemptId = null;
            return;
        }
        if (circuit.state == CircuitState.CLOSED) {
            circuit.failures.clear();
        }
    }

    private static void applyFailure(
            MutableCircuit circuit,
            CircuitPermit permit,
            Instant now
    ) {
        if (permit.acquiredState() == CircuitState.HALF_OPEN) {
            open(circuit, now);
            return;
        }
        if (circuit.state != CircuitState.CLOSED) {
            return;
        }
        trimFailures(circuit, now);
        circuit.failures.addLast(now);
        if (circuit.failures.size() >= FAILURE_THRESHOLD) {
            open(circuit, now);
        }
    }

    private static void applyAbandoned(
            MutableCircuit circuit,
            CircuitPermit permit
    ) {
        if (permit.acquiredState() == CircuitState.HALF_OPEN) {
            circuit.halfOpenProbeAttemptId = null;
        }
    }

    private void pruneTerminalReceipts(Instant now) {
        Instant cutoff = now.minus(TERMINAL_RECEIPT_RETENTION);
        Iterator<Map.Entry<UUID, StoredCompletion>> iterator =
                terminalReceipts.entrySet().iterator();
        while (iterator.hasNext()) {
            StoredCompletion stored = iterator.next().getValue();
            if (stored.completedAt().isBefore(cutoff)) {
                iterator.remove();
            }
        }
        while (terminalReceipts.size() > MAX_TERMINAL_RECEIPTS) {
            removeOldestTerminalReceipt();
        }
    }

    private void ensureTerminalCapacity() {
        while (terminalReceipts.size() >= MAX_TERMINAL_RECEIPTS) {
            removeOldestTerminalReceipt();
        }
    }

    private void removeOldestTerminalReceipt() {
        Iterator<UUID> iterator = terminalReceipts.keySet().iterator();
        if (iterator.hasNext()) {
            iterator.next();
            iterator.remove();
        }
    }

    private MutableCircuit requiredCircuit(CircuitKey key) {
        MutableCircuit circuit = circuits.get(key);
        if (circuit == null) {
            throw new IllegalArgumentException(
                    "semantic circuit permit has no circuit"
            );
        }
        return circuit;
    }

    private static void requireKey(
            CircuitKey key,
            CircuitPermit permit
    ) {
        if (!key.equals(permit.key())) {
            throw new IllegalArgumentException(
                    "semantic circuit attempt binding is invalid"
            );
        }
    }

    private static void requireSamePermit(
            CircuitPermit expected,
            CircuitPermit actual
    ) {
        if (!expected.equals(actual)) {
            throw new IllegalArgumentException(
                    "semantic circuit permit identity is invalid"
            );
        }
    }

    private static void trimFailures(
            MutableCircuit circuit,
            Instant now
    ) {
        Instant cutoff = now.minus(FAILURE_WINDOW);
        while (!circuit.failures.isEmpty()
                && circuit.failures.peekFirst().isBefore(cutoff)) {
            circuit.failures.removeFirst();
        }
    }

    private static void open(
            MutableCircuit circuit,
            Instant now
    ) {
        circuit.state = CircuitState.OPEN;
        circuit.openUntil = now.plus(OPEN_DURATION);
        circuit.halfOpenProbeAttemptId = null;
    }

    private static CircuitSnapshot snapshot(MutableCircuit circuit) {
        return new CircuitSnapshot(
                circuit.state,
                circuit.failures.size(),
                circuit.openUntil,
                circuit.halfOpenProbeAttemptId != null,
                circuit.activePermits
        );
    }

    private static PermitCompletion completion(
            StoredCompletion stored,
            boolean replay
    ) {
        return new PermitCompletion(
                stored.permit(),
                stored.outcome(),
                replay,
                stored.completedAt(),
                stored.snapshot()
        );
    }

    private static final class MutableCircuit {

        private final ArrayDeque<Instant> failures = new ArrayDeque<>();
        private CircuitState state = CircuitState.CLOSED;
        private Instant openUntil;
        private UUID halfOpenProbeAttemptId;
        private int activePermits;
    }

    private record StoredCompletion(
            CircuitPermit permit,
            PermitOutcome outcome,
            Instant completedAt,
            CircuitSnapshot snapshot
    ) {
    }

    public record CircuitKey(
            String runtimeFingerprint,
            String modelFingerprint
    ) {

        public CircuitKey {
            hash(runtimeFingerprint, "runtimeFingerprint");
            hash(modelFingerprint, "modelFingerprint");
        }

        private static void hash(String value, String field) {
            if (value == null || !value.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                        field + " must be lowercase SHA-256"
                );
            }
        }
    }

    public record CircuitPermit(
            UUID attemptId,
            CircuitKey key,
            CircuitState acquiredState,
            Instant acquiredAt,
            Instant expiresAt
    ) {

        public CircuitPermit {
            Objects.requireNonNull(attemptId, "attemptId");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(acquiredState, "acquiredState");
            Objects.requireNonNull(acquiredAt, "acquiredAt");
            Objects.requireNonNull(expiresAt, "expiresAt");
            if (acquiredState == CircuitState.OPEN
                    || !expiresAt.equals(acquiredAt.plus(PERMIT_TTL))) {
                throw new IllegalArgumentException(
                        "semantic circuit permit is invalid"
                );
            }
        }
    }

    public record PermitDecision(
            boolean permitted,
            boolean replay,
            CircuitPermit permit,
            CircuitSnapshot snapshot
    ) {

        public PermitDecision {
            Objects.requireNonNull(snapshot, "snapshot");
            if (permitted != (permit != null)
                    || permitted && replay) {
                throw new IllegalArgumentException(
                        "semantic circuit permit decision is invalid"
                );
            }
        }

        private static PermitDecision permitted(
                CircuitPermit permit,
                CircuitSnapshot snapshot
        ) {
            return new PermitDecision(true, false, permit, snapshot);
        }

        private static PermitDecision rejected(
                CircuitSnapshot snapshot
        ) {
            return new PermitDecision(false, false, null, snapshot);
        }

        private static PermitDecision replay(
                CircuitSnapshot snapshot
        ) {
            return new PermitDecision(false, true, null, snapshot);
        }

        public Optional<CircuitPermit> optionalPermit() {
            return Optional.ofNullable(permit);
        }
    }

    public record PermitCompletion(
            CircuitPermit permit,
            PermitOutcome outcome,
            boolean replay,
            Instant completedAt,
            CircuitSnapshot snapshot
    ) {

        public PermitCompletion {
            Objects.requireNonNull(permit, "permit");
            Objects.requireNonNull(outcome, "outcome");
            Objects.requireNonNull(completedAt, "completedAt");
            Objects.requireNonNull(snapshot, "snapshot");
            if (completedAt.isBefore(permit.acquiredAt())) {
                throw new IllegalArgumentException(
                        "semantic circuit completion is invalid"
                );
            }
        }
    }

    public record CircuitSnapshot(
            CircuitState state,
            int consecutiveFailuresInWindow,
            Instant openUntil,
            boolean halfOpenProbeInFlight,
            int activePermits
    ) {

        public CircuitSnapshot {
            Objects.requireNonNull(state, "state");
            boolean invalidOpenDeadline = (state == CircuitState.OPEN)
                    != (openUntil != null);
            boolean invalidHalfOpenProbe = halfOpenProbeInFlight
                    && (state != CircuitState.HALF_OPEN
                    || activePermits < 1);
            if (consecutiveFailuresInWindow < 0
                    || activePermits < 0
                    || invalidOpenDeadline
                    || invalidHalfOpenProbe) {
                throw new IllegalArgumentException(
                        "semantic circuit snapshot is invalid"
                );
            }
        }
    }

    public record SweepResult(
            int inspected,
            int abandoned,
            int remainingActive
    ) {

        public SweepResult {
            if (inspected < 0
                    || abandoned < 0
                    || abandoned > inspected
                    || remainingActive < 0) {
                throw new IllegalArgumentException(
                        "semantic circuit sweep result is invalid"
                );
            }
        }
    }

    public enum PermitOutcome {
        SUCCESS,
        FAILURE,
        ABANDONED
    }

    public enum CircuitState {
        CLOSED,
        OPEN,
        HALF_OPEN
    }
}
