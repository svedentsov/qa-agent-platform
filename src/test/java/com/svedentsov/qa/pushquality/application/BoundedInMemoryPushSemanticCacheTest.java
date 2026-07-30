package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticCachePort
        .CacheWriteResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .FingerprintComponent;
import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .FullEvaluationFingerprint;
import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .SemanticTerminalOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimType;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RationaleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.infrastructure
        .BoundedInMemoryPushSemanticCache;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

class BoundedInMemoryPushSemanticCacheTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "00000000-0000-0000-0000-000000000301"
    );
    private static final Instant NOW = Instant.parse(
            "2026-07-28T12:00:00Z"
    );

    @Test
    void enforcesEntryAndProjectLruWithoutCrossProjectReuse() {
        MutableClock clock = new MutableClock(NOW);
        try (var cache = cache(2, 2, Duration.ofMinutes(15), clock)) {
            FullEvaluationFingerprint first = fingerprint(
                    PROJECT_ID,
                    "1".repeat(64)
            );
            FullEvaluationFingerprint second = fingerprint(
                    PROJECT_ID,
                    "2".repeat(64)
            );
            FullEvaluationFingerprint third = fingerprint(
                    PROJECT_ID,
                    "3".repeat(64)
            );

            assertThat(cache.putIfAbsent(entry(first, "first", 1)))
                    .isEqualTo(CacheWriteResult.STORED);
            assertThat(cache.putIfAbsent(entry(second, "second", 2)))
                    .isEqualTo(CacheWriteResult.STORED);
            assertThat(cache.find(PROJECT_ID, first.digest())).isPresent();
            assertThat(cache.putIfAbsent(entry(third, "third", 3)))
                    .isEqualTo(CacheWriteResult.STORED);

            assertThat(cache.find(PROJECT_ID, first.digest())).isPresent();
            assertThat(cache.find(PROJECT_ID, second.digest())).isEmpty();
            assertThat(cache.find(PROJECT_ID, third.digest())).isPresent();

            UUID projectTwo = new UUID(0, 302);
            UUID projectThree = new UUID(0, 303);
            FullEvaluationFingerprint secondProject = fingerprint(
                    projectTwo,
                    "4".repeat(64)
            );
            FullEvaluationFingerprint thirdProject = fingerprint(
                    projectThree,
                    "5".repeat(64)
            );
            cache.putIfAbsent(entry(secondProject, "fourth", 4));
            cache.find(projectTwo, secondProject.digest());
            cache.putIfAbsent(entry(thirdProject, "fifth", 5));

            assertThat(cache.projectCount()).isEqualTo(2);
            assertThat(cache.find(PROJECT_ID, first.digest())).isEmpty();
            assertThat(cache.find(
                    projectTwo,
                    secondProject.digest()
            )).isPresent();
            assertThat(cache.find(
                    projectThree,
                    thirdProject.digest()
            )).isPresent();
        }
    }

    @Test
    void insertOnceIsIdempotentOnlyForTheSamePayload() {
        MutableClock clock = new MutableClock(NOW);
        try (var cache = cache(2, 2, Duration.ofMinutes(15), clock)) {
            FullEvaluationFingerprint fingerprint = fingerprint(
                    PROJECT_ID,
                    "1".repeat(64)
            );
            PushSemanticCacheEntry initial = entry(
                    fingerprint,
                    "same",
                    1
            );
            PushSemanticCacheEntry samePayloadNewProvenance = entry(
                    fingerprint,
                    "same",
                    2
            );
            PushSemanticCacheEntry conflict = entry(
                    fingerprint,
                    "different",
                    3
            );

            assertThat(cache.putIfAbsent(initial))
                    .isEqualTo(CacheWriteResult.STORED);
            assertThat(cache.putIfAbsent(samePayloadNewProvenance))
                    .isEqualTo(CacheWriteResult.EXISTING_SAME_OUTPUT);
            assertThat(cache.putIfAbsent(conflict))
                    .isEqualTo(CacheWriteResult.CONFLICT);
            assertThat(cache.evictIfSame(
                    PROJECT_ID,
                    fingerprint.digest(),
                    samePayloadNewProvenance
            )).isFalse();
            assertThat(cache.find(
                    PROJECT_ID,
                    fingerprint.digest()
            ).orElseThrow().sourceStageAttemptRef())
                    .isEqualTo(initial.sourceStageAttemptRef());
        }
    }

    @Test
    void scheduledSweepPurgesIdlePrivatePayloadAfterRetention() {
        MutableClock clock = new MutableClock(NOW);
        try (var cache = cache(2, 2, Duration.ofMillis(100), clock)) {
            FullEvaluationFingerprint fingerprint = fingerprint(
                    PROJECT_ID,
                    "1".repeat(64)
            );
            cache.putIfAbsent(entry(
                    fingerprint,
                    "private-evidence-sentinel",
                    1
            ));
            assertThat(cache.projectCount()).isEqualTo(1);

            clock.advanceTo(NOW.plusSeconds(3_601));

            await().atMost(Duration.ofSeconds(2)).untilAsserted(
                    () -> assertThat(cache.projectCount()).isZero()
            );
        }
    }

    @Test
    void concurrentConflictingWritersChooseExactlyOneImmutableValue() {
        MutableClock clock = new MutableClock(NOW);
        try (var cache = cache(2, 2, Duration.ofMinutes(15), clock)) {
            FullEvaluationFingerprint fingerprint = fingerprint(
                    PROJECT_ID,
                    "1".repeat(64)
            );
            PushSemanticCacheEntry first = entry(
                    fingerprint,
                    "first",
                    1
            );
            PushSemanticCacheEntry second = entry(
                    fingerprint,
                    "second",
                    2
            );

            CompletableFuture<CacheWriteResult> firstWrite =
                    CompletableFuture.supplyAsync(
                            () -> cache.putIfAbsent(first)
                    );
            CompletableFuture<CacheWriteResult> secondWrite =
                    CompletableFuture.supplyAsync(
                            () -> cache.putIfAbsent(second)
                    );
            List<CacheWriteResult> results = List.of(
                    firstWrite.join(),
                    secondWrite.join()
            );

            assertThat(results)
                    .containsExactlyInAnyOrder(
                            CacheWriteResult.STORED,
                            CacheWriteResult.CONFLICT
                    );
            PushSemanticCacheEntry stored = cache.find(
                    PROJECT_ID,
                    fingerprint.digest()
            ).orElseThrow();
            assertThat(stored.output()).isIn(first.output(), second.output());
            assertThat(stored.outputFingerprint()).isEqualTo(
                    PushSemanticOutputFingerprint.digest(stored.output())
            );
        }
    }

    @Test
    void callerMustSupplyExplicitSafeBoundsAndCleanupCadence() {
        assertThatThrownBy(() -> new BoundedInMemoryPushSemanticCache(
                0,
                1,
                Duration.ofMinutes(15),
                Clock.systemUTC()
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BoundedInMemoryPushSemanticCache(
                1,
                0,
                Duration.ofMinutes(15),
                Clock.systemUTC()
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BoundedInMemoryPushSemanticCache(
                1,
                1,
                Duration.ofMinutes(16),
                Clock.systemUTC()
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BoundedInMemoryPushSemanticCache(
                1,
                1,
                Duration.ofMillis(99),
                Clock.systemUTC()
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BoundedInMemoryPushSemanticCache(
                101,
                1,
                Duration.ofMillis(100),
                Clock.systemUTC()
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("too aggressive");
        assertThatThrownBy(() -> new BoundedInMemoryPushSemanticCache(
                100_001,
                10,
                Duration.ofMinutes(15),
                Clock.systemUTC()
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("safety bound");
    }

    private BoundedInMemoryPushSemanticCache cache(
            int entries,
            int projects,
            Duration cleanupInterval,
            Clock clock
    ) {
        return new BoundedInMemoryPushSemanticCache(
                entries,
                projects,
                cleanupInterval,
                clock
        );
    }

    private PushSemanticCacheEntry entry(
            FullEvaluationFingerprint fingerprint,
            String excerpt,
            int provenance
    ) {
        ClaimExtractOutput output = output(excerpt);
        String outputFingerprint = PushSemanticOutputFingerprint.digest(
                output
        );
        PushSemanticValidationReceipt receipt =
                new PushSemanticValidationReceipt(
                        fingerprint.digest(),
                        fingerprint.components().get(
                                FingerprintComponent.TASK_INPUT_FINGERPRINT
                        ),
                        outputFingerprint,
                        new UUID(0, provenance),
                        new UUID(1, provenance),
                        SemanticTerminalOutcome.COMPLETED,
                        List.of("item-1"),
                        List.of("item-1"),
                        true,
                        true,
                        true,
                        true,
                        true,
                        true,
                        true,
                        true,
                        true
                );
        return new PushSemanticCacheEntry(
                fingerprint,
                output,
                receipt,
                NOW,
                NOW.plusSeconds(3_600)
        );
    }

    private ClaimExtractOutput output(String excerpt) {
        int length = excerpt.codePointCount(0, excerpt.length());
        return new ClaimExtractOutput(
                "claim-extract-v1",
                List.of(new ClaimItemResult(
                        "item-1",
                        "9".repeat(64),
                        ItemResultStatus.COMPLETED,
                        List.of(new ClaimCandidate(
                                ClaimType.DISCOUNT,
                                new EvidenceSpan(
                                        SemanticContentField.TITLE,
                                        0,
                                        length,
                                        excerpt
                                ),
                                excerpt,
                                RationaleCode.EXPLICIT_LITERAL
                        )),
                        null
                ))
        );
    }

    private FullEvaluationFingerprint fingerprint(
            UUID projectId,
            String taskInputFingerprint
    ) {
        EnumMap<FingerprintComponent, String> components =
                new EnumMap<>(FingerprintComponent.class);
        for (FingerprintComponent component : FingerprintComponent.values()) {
            String value = switch (component.valueKind()) {
                case LOCALE -> "ru-RU";
                case CODE -> "PINNED";
                case VERSION -> "pinned-v1";
                case SHA256 -> "a".repeat(64);
                case UNSIGNED_INTEGER -> "1";
                case SIGNED_INTEGER -> "424242";
                case DECIMAL -> "1";
                case BOOLEAN -> "false";
            };
            components.put(component, value);
        }
        components.put(
                FingerprintComponent.OUTPUT_SCHEMA_VERSION,
                "claim-extract-v1"
        );
        components.put(
                FingerprintComponent.TASK_INPUT_FINGERPRINT,
                taskInputFingerprint
        );
        return new FullEvaluationFingerprint(
                projectId,
                "9".repeat(64),
                SemanticTaskType.CLAIM_EXTRACT,
                components
        );
    }

    private static final class MutableClock extends Clock {

        private volatile Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        private void advanceTo(Instant value) {
            instant = value;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
