package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushSemanticCacheEntry;
import com.svedentsov.qa.pushquality.application.PushSemanticCachePort;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * Volatile, globally bounded project-partitioned LRU cache.
 *
 * <p>A process restart is a safe cache miss. The project/entry bounds and
 * cleanup interval are mandatory because no semantic-cache product defaults
 * have been approved. A daemon sweep releases private outputs after their
 * authoritative source-retention deadline even when a project becomes idle.</p>
 */
public final class BoundedInMemoryPushSemanticCache
        implements PushSemanticCachePort, AutoCloseable {

    private static final long MAXIMUM_TOTAL_ENTRY_CAPACITY = 10_000L;

    private final int maximumEntriesPerProject;
    private final int maximumProjects;
    private final Clock clock;
    private final ScheduledExecutorService cleanup;
    private final LinkedHashMap<UUID, ProjectCache> projects =
            new LinkedHashMap<>(16, 0.75F, true);
    private boolean closed;

    public BoundedInMemoryPushSemanticCache(
            int maximumEntriesPerProject,
            int maximumProjects,
            Duration cleanupInterval,
            Clock clock
    ) {
        if (maximumEntriesPerProject < 1) {
            throw new IllegalArgumentException(
                    "maximumEntriesPerProject must be positive"
            );
        }
        if (maximumProjects < 1) {
            throw new IllegalArgumentException(
                    "maximumProjects must be positive"
            );
        }
        if ((long) maximumEntriesPerProject * maximumProjects
                > MAXIMUM_TOTAL_ENTRY_CAPACITY) {
            throw new IllegalArgumentException(
                    "configured semantic cache capacity exceeds safety bound"
            );
        }
        Duration interval = Objects.requireNonNull(
                cleanupInterval,
                "cleanupInterval"
        );
        if (interval.compareTo(Duration.ofMillis(100)) < 0
                || interval.compareTo(Duration.ofMinutes(15)) > 0) {
            throw new IllegalArgumentException(
                    "cleanupInterval must be in [100ms, 15m]"
            );
        }
        long totalCapacity =
                (long) maximumEntriesPerProject * maximumProjects;
        if ((interval.compareTo(Duration.ofSeconds(1)) < 0
                && totalCapacity > 100)
                || (interval.compareTo(Duration.ofMinutes(1)) < 0
                && totalCapacity > 1_000)) {
            throw new IllegalArgumentException(
                    "cleanup cadence is too aggressive for cache capacity"
            );
        }
        this.maximumEntriesPerProject = maximumEntriesPerProject;
        this.maximumProjects = maximumProjects;
        this.clock = Objects.requireNonNull(clock, "clock");
        this.cleanup = Executors.newSingleThreadScheduledExecutor(
                cleanupThreadFactory()
        );
        long delayMillis = interval.toMillis();
        cleanup.scheduleWithFixedDelay(
                this::safeEvictExpired,
                delayMillis,
                delayMillis,
                TimeUnit.MILLISECONDS
        );
    }

    @Override
    public Optional<PushSemanticCacheEntry> find(
            UUID projectId,
            String evaluationFingerprint
    ) {
        UUID requiredProjectId = Objects.requireNonNull(
                projectId,
                "projectId"
        );
        String requiredFingerprint = requireHash(
                evaluationFingerprint,
                "evaluationFingerprint"
        );
        synchronized (projects) {
            ensureOpen();
            ProjectCache projectCache = projects.get(requiredProjectId);
            if (projectCache == null) {
                return Optional.empty();
            }
            PushSemanticCacheEntry entry = projectCache.entries.get(
                    requiredFingerprint
            );
            if (entry != null && entry.isExpiredAt(clock.instant())) {
                projectCache.entries.remove(requiredFingerprint);
                if (projectCache.entries.isEmpty()) {
                    projects.remove(requiredProjectId);
                }
                return Optional.empty();
            }
            if (entry == null
                    || !entry.evaluationFingerprint()
                    .projectId()
                    .equals(requiredProjectId)
                    || !entry.evaluationFingerprint()
                    .digest()
                    .equals(requiredFingerprint)) {
                return Optional.empty();
            }
            return Optional.of(entry);
        }
    }

    @Override
    public CacheWriteResult putIfAbsent(PushSemanticCacheEntry entry) {
        PushSemanticCacheEntry requiredEntry = Objects.requireNonNull(
                entry,
                "entry"
        );
        UUID projectId = requiredEntry.evaluationFingerprint().projectId();
        String fingerprint = requiredEntry.evaluationFingerprint().digest();
        synchronized (projects) {
            ensureOpen();
            Instant now = clock.instant();
            if (requiredEntry.isExpiredAt(now)) {
                throw new IllegalArgumentException(
                        "expired semantic output cannot enter the cache"
                );
            }
            ProjectCache projectCache = projects.get(projectId);
            if (projectCache == null) {
                evictEldestProjectIfFull();
                projectCache = new ProjectCache();
                projects.put(projectId, projectCache);
            }
            PushSemanticCacheEntry existing = projectCache.entries.get(
                    fingerprint
            );
            if (existing != null && existing.isExpiredAt(now)) {
                projectCache.entries.remove(fingerprint);
                existing = null;
            }
            if (existing != null) {
                return sameOutput(existing, requiredEntry)
                        ? CacheWriteResult.EXISTING_SAME_OUTPUT
                        : CacheWriteResult.CONFLICT;
            }
            evictEldestEntryIfFull(projectCache);
            projectCache.entries.put(fingerprint, requiredEntry);
            return CacheWriteResult.STORED;
        }
    }

    @Override
    public boolean evictIfSame(
            UUID projectId,
            String evaluationFingerprint,
            PushSemanticCacheEntry expectedEntry
    ) {
        UUID requiredProjectId = Objects.requireNonNull(
                projectId,
                "projectId"
        );
        String requiredEvaluationFingerprint = requireHash(
                evaluationFingerprint,
                "evaluationFingerprint"
        );
        PushSemanticCacheEntry requiredEntry = Objects.requireNonNull(
                expectedEntry,
                "expectedEntry"
        );
        synchronized (projects) {
            ensureOpen();
            ProjectCache projectCache = projects.get(requiredProjectId);
            if (projectCache == null) {
                return false;
            }
            PushSemanticCacheEntry existing = projectCache.entries.get(
                    requiredEvaluationFingerprint
            );
            if (existing != requiredEntry) {
                return false;
            }
            projectCache.entries.remove(requiredEvaluationFingerprint);
            if (projectCache.entries.isEmpty()) {
                projects.remove(requiredProjectId);
            }
            return true;
        }
    }

    public int evictExpired() {
        synchronized (projects) {
            ensureOpen();
            return evictExpiredLocked(clock.instant());
        }
    }

    public int size(UUID projectId) {
        synchronized (projects) {
            ensureOpen();
            UUID requiredProjectId = Objects.requireNonNull(
                    projectId,
                    "projectId"
            );
            ProjectCache projectCache = projects.get(requiredProjectId);
            if (projectCache != null) {
                Instant now = clock.instant();
                projectCache.entries.entrySet().removeIf(
                        entry -> entry.getValue().isExpiredAt(now)
                );
                if (projectCache.entries.isEmpty()) {
                    projects.remove(requiredProjectId);
                    projectCache = null;
                }
            }
            return projectCache == null
                    ? 0
                    : projectCache.entries.size();
        }
    }

    public int projectCount() {
        synchronized (projects) {
            ensureOpen();
            return projects.size();
        }
    }

    @Override
    public void close() {
        synchronized (projects) {
            if (closed) {
                return;
            }
            closed = true;
            projects.clear();
        }
        cleanup.shutdownNow();
    }

    private boolean sameOutput(
            PushSemanticCacheEntry existing,
            PushSemanticCacheEntry candidate
    ) {
        return existing.outputFingerprint().equals(
                candidate.outputFingerprint()
        ) && existing.output().equals(candidate.output());
    }

    private void evictEldestEntryIfFull(ProjectCache projectCache) {
        if (projectCache.entries.size() < maximumEntriesPerProject) {
            return;
        }
        Iterator<Map.Entry<String, PushSemanticCacheEntry>> iterator =
                projectCache.entries.entrySet().iterator();
        if (iterator.hasNext()) {
            iterator.next();
            iterator.remove();
        }
    }

    private void evictEldestProjectIfFull() {
        if (projects.size() < maximumProjects) {
            return;
        }
        Iterator<Map.Entry<UUID, ProjectCache>> iterator =
                projects.entrySet().iterator();
        if (iterator.hasNext()) {
            iterator.next();
            iterator.remove();
        }
    }

    private int evictExpiredLocked(Instant now) {
        int removed = 0;
        Iterator<Map.Entry<UUID, ProjectCache>> projectsIterator =
                projects.entrySet().iterator();
        while (projectsIterator.hasNext()) {
            ProjectCache projectCache = projectsIterator.next().getValue();
            int before = projectCache.entries.size();
            projectCache.entries.entrySet().removeIf(
                    entry -> entry.getValue().isExpiredAt(now)
            );
            removed += before - projectCache.entries.size();
            if (projectCache.entries.isEmpty()) {
                projectsIterator.remove();
            }
        }
        return removed;
    }

    private void safeEvictExpired() {
        try {
            evictExpired();
        } catch (RuntimeException ignoredCleanupFailure) {
            // A later sweep/read/write retries cleanup; no payload is returned.
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException(
                    "semantic cache is closed"
            );
        }
    }

    private static ThreadFactory cleanupThreadFactory() {
        return runnable -> {
            Thread thread = new Thread(
                    runnable,
                    "push-semantic-cache-retention"
            );
            thread.setDaemon(true);
            return thread;
        };
    }

    private static String requireHash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    field + " must be lowercase SHA-256"
            );
        }
        return value;
    }

    private static final class ProjectCache {

        private final LinkedHashMap<String, PushSemanticCacheEntry> entries =
                new LinkedHashMap<>(16, 0.75F, true);
    }
}
