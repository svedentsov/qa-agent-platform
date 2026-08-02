package com.svedentsov.qa.pushquality.application;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Run-local explicit per-item coverage and bounded checkpoint policy.
 */
public final class PushSemanticCoverageTracker {

    public static final int CHECKPOINT_ROWS = 500;
    public static final Duration CHECKPOINT_INTERVAL =
            Duration.ofSeconds(30);

    private final Set<String> expectedItemRefs;
    private final Map<String, ItemCoverage> outcomes =
            new LinkedHashMap<>();
    private int processedSinceCheckpoint;
    private Instant lastCheckpointAt;

    private PushSemanticCoverageTracker(
            Set<String> expectedItemRefs,
            Instant startedAt
    ) {
        this.expectedItemRefs = expectedItemRefs;
        this.lastCheckpointAt = startedAt;
    }

    public static PushSemanticCoverageTracker start(
            List<String> expectedItemRefs,
            Instant startedAt
    ) {
        List<String> requested = List.copyOf(
                Objects.requireNonNull(
                        expectedItemRefs,
                        "expectedItemRefs"
                )
        );
        LinkedHashSet<String> unique = new LinkedHashSet<>(requested);
        if (requested.isEmpty()
                || unique.size() != requested.size()
                || unique.stream().anyMatch(value ->
                value == null
                        || !value.matches(
                        "[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}"
                ))) {
            throw new IllegalArgumentException(
                    "semantic coverage requires unique bounded item refs"
            );
        }
        return new PushSemanticCoverageTracker(
                Collections.unmodifiableSet(
                        new LinkedHashSet<>(unique)
                ),
                Objects.requireNonNull(startedAt, "startedAt")
        );
    }

    public synchronized void record(
            String itemRef,
            ItemSemanticState state,
            PushSemanticStageAttempt.FailureReason reason
    ) {
        if (!expectedItemRefs.contains(itemRef)
                || outcomes.containsKey(itemRef)) {
            throw new IllegalArgumentException(
                    "semantic coverage item is unknown or already terminal"
            );
        }
        outcomes.put(
                itemRef,
                new ItemCoverage(itemRef, state, reason)
        );
        processedSinceCheckpoint++;
    }

    public synchronized boolean checkpointRequired(Instant now) {
        Instant current = Objects.requireNonNull(now, "now");
        return processedSinceCheckpoint >= CHECKPOINT_ROWS
                || !current.isBefore(
                lastCheckpointAt.plus(CHECKPOINT_INTERVAL)
        );
    }

    public synchronized CoverageCheckpoint checkpoint(Instant now) {
        Instant current = Objects.requireNonNull(now, "now");
        if (current.isBefore(lastCheckpointAt)) {
            throw new IllegalArgumentException(
                    "semantic checkpoint time cannot move backwards"
            );
        }
        CoverageCheckpoint checkpoint = new CoverageCheckpoint(
                outcomes.size(),
                expectedItemRefs.size() - outcomes.size(),
                current
        );
        processedSinceCheckpoint = 0;
        lastCheckpointAt = current;
        return checkpoint;
    }

    public synchronized CoverageResult finishFailClosed(
            PushSemanticStageAttempt.FailureReason missingReason
    ) {
        Objects.requireNonNull(missingReason, "missingReason");
        for (String itemRef : expectedItemRefs) {
            outcomes.computeIfAbsent(
                    itemRef,
                    ignored -> new ItemCoverage(
                            itemRef,
                            missingReason
                                    == PushSemanticStageAttempt.FailureReason
                                    .BUDGET_EXHAUSTED
                                    ? ItemSemanticState.BUDGET_EXHAUSTED
                                    : ItemSemanticState.UNAVAILABLE,
                            missingReason
                    )
            );
        }
        List<ItemCoverage> ordered = new ArrayList<>(
                expectedItemRefs.size()
        );
        for (String itemRef : expectedItemRefs) {
            ordered.add(outcomes.get(itemRef));
        }
        boolean partial = ordered.stream().anyMatch(
                item -> !item.state().successful()
        );
        return new CoverageResult(
                partial ? CoverageState.PARTIAL : CoverageState.COMPLETE,
                partial
                        ? ReleaseDisposition.REVIEW_REQUIRED
                        : ReleaseDisposition.NO_ADDITIONAL_RESTRICTION,
                ordered,
                partial
        );
    }

    public record ItemCoverage(
            String itemRef,
            ItemSemanticState state,
            PushSemanticStageAttempt.FailureReason reason
    ) {

        public ItemCoverage {
            Objects.requireNonNull(itemRef, "itemRef");
            state = Objects.requireNonNull(state, "state");
            if (state.successful() == (reason != null)) {
                throw new IllegalArgumentException(
                        "semantic coverage reason/state is inconsistent"
                );
            }
        }
    }

    public record CoverageCheckpoint(
            int terminalItems,
            int remainingItems,
            Instant checkpointedAt
    ) {
    }

    public record CoverageResult(
            CoverageState coverageState,
            ReleaseDisposition releaseDisposition,
            List<ItemCoverage> items,
            boolean partialFailure
    ) {

        public CoverageResult {
            Objects.requireNonNull(coverageState, "coverageState");
            Objects.requireNonNull(
                    releaseDisposition,
                    "releaseDisposition"
            );
            items = List.copyOf(items);
        }
    }

    public enum ItemSemanticState {
        COMPLETED(true),
        NO_FINDINGS(true),
        ABSTAIN(false),
        INVALID_OUTPUT(false),
        REJECTED_BY_VALIDATOR(false),
        RETRYABLE_FAILURE(false),
        UNAVAILABLE(false),
        BUDGET_EXHAUSTED(false);

        private final boolean successful;

        ItemSemanticState(boolean successful) {
            this.successful = successful;
        }

        public boolean successful() {
            return successful;
        }
    }

    public enum CoverageState {
        COMPLETE,
        PARTIAL
    }

    public enum ReleaseDisposition {
        NO_ADDITIONAL_RESTRICTION,
        REVIEW_REQUIRED
    }
}
