package com.svedentsov.qa.audit.export;

import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditQueryFilter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public final class AuditExportService {

    private final AuditExportProperties properties;
    private final AuditExportJobRepository jobs;
    private final AuditExportRowSource rows;
    private final AuditExportArtifactStore artifacts;
    private final AuditExportAuditTrail trail;
    private final AuditExportMetrics metrics;
    private final AuditExportUnitOfWork unitOfWork;
    private final Clock clock;
    private final SecureRandom random;

    @Autowired
    public AuditExportService(
            AuditExportProperties properties,
            AuditExportJobRepository jobs,
            AuditExportRowSource rows,
            AuditExportArtifactStore artifacts,
            AuditExportAuditTrail trail,
            AuditExportMetrics metrics,
            AuditExportUnitOfWork unitOfWork
    ) {
        this(properties, jobs, rows, artifacts, trail, metrics, unitOfWork,
                Clock.systemUTC(), new SecureRandom());
    }

    AuditExportService(
            AuditExportProperties properties,
            AuditExportJobRepository jobs,
            AuditExportRowSource rows,
            AuditExportArtifactStore artifacts,
            AuditExportAuditTrail trail,
            AuditExportMetrics metrics,
            Clock clock,
            SecureRandom random
    ) {
        this(properties, jobs, rows, artifacts, trail, metrics,
                AuditExportUnitOfWork.passthroughForTesting(), clock, random);
    }

    AuditExportService(
            AuditExportProperties properties,
            AuditExportJobRepository jobs,
            AuditExportRowSource rows,
            AuditExportArtifactStore artifacts,
            AuditExportAuditTrail trail,
            AuditExportMetrics metrics,
            AuditExportUnitOfWork unitOfWork,
            Clock clock,
            SecureRandom random
    ) {
        this.properties = properties;
        this.jobs = jobs;
        this.rows = rows;
        this.artifacts = artifacts;
        this.trail = trail;
        this.metrics = metrics;
        this.unitOfWork = unitOfWork;
        this.clock = clock;
        this.random = random;
    }

    public Mono<AuditExportApiDtos.Created> create(
            AuditExportApiDtos.CreateRequest request,
            AuditAuthorizedScope scope
    ) {
        return Mono.defer(() -> {
            properties.requireEnabled();
            if (request == null || request.format() == null || scope == null) {
                throw AuditExportException.invalidRequest();
            }
            String timezone = timezone(request.timezone());
            Instant now = clock.instant();
            AuditQueryFilter filter = AuditQueryFilter.parse(parameters(request.filters()), now);
            UUID jobId = UUID.randomUUID();
            String token = token();
            AuditExportJob job = new AuditExportJob(
                    jobId,
                    scope.subjectId(),
                    scope,
                    digest(scope.canonical()),
                    filter,
                    digest(filter.canonical()),
                    now,
                    request.format(),
                    timezone,
                    AuditExportStatus.PENDING,
                    0, 0, null, null,
                    digest(token), 0, null,
                    now, null, null, now.plus(properties.artifactTtl())
            );
            return rows.count(filter, scope)
                    .flatMap(count -> count > properties.maxRows()
                            ? Mono.error(AuditExportException.limitExceeded())
                            : unitOfWork.execute(jobs.create(job)
                                            .then(trail.requested(job, now)))
                                    .thenReturn(new AuditExportApiDtos.Created(
                                            jobId, AuditExportStatus.PENDING, token,
                                            job.snapshotAt(), job.expiresAt()
                                    ))
                                    .doOnSuccess(ignored -> metrics.requested()));
        });
    }

    public Mono<AuditExportApiDtos.Status> status(UUID jobId, AuditAuthorizedScope currentScope) {
        return owned(jobId, currentScope).map(this::statusDto);
    }

    public Mono<AuditExportApiDtos.Status> cancel(UUID jobId, AuditAuthorizedScope currentScope) {
        return Mono.defer(() -> {
            properties.requireEnabled();
            requireScope(currentScope);
            Instant now = clock.instant();
            return jobs.cancel(jobId, currentScope.subjectId(), now)
                    .switchIfEmpty(Mono.error(AuditExportException.notFound()))
                    .flatMap(job -> cleanup(job).thenReturn(statusDto(job)));
        });
    }

    public Mono<Download> download(UUID jobId, String rawToken, AuditAuthorizedScope currentScope) {
        return Mono.defer(() -> {
            properties.requireEnabled();
            requireScope(currentScope);
            if (rawToken == null || rawToken.length() < 32 || rawToken.length() > 200) {
                throw AuditExportException.invalidDownloadToken();
            }
            String tokenHash = digest(rawToken);
            Instant now = clock.instant();
            return jobs.findOwned(jobId, currentScope.subjectId())
                    .switchIfEmpty(Mono.error(AuditExportException.notFound()))
                    .flatMap(job -> {
                        if (job.status() == AuditExportStatus.EXPIRED
                                || job.status() == AuditExportStatus.DOWNLOADED
                                || !job.expiresAt().isAfter(now)) {
                            return Mono.error(AuditExportException.expired());
                        }
                        if (job.status() != AuditExportStatus.COMPLETED || job.artifactRef() == null) {
                            return Mono.error(AuditExportException.notReady());
                        }
                        if (!MessageDigest.isEqual(
                                job.downloadTokenHash().getBytes(StandardCharsets.US_ASCII),
                                tokenHash.getBytes(StandardCharsets.US_ASCII))) {
                            return Mono.error(AuditExportException.invalidDownloadToken());
                        }
                        return artifacts.read(job.jobId(), job.artifactRef())
                                .flatMap(bytes -> unitOfWork.execute(jobs.claimDownload(
                                                        job.jobId(), currentScope.subjectId(), tokenHash, now
                                                )
                                                .switchIfEmpty(Mono.error(AuditExportException.expired()))
                                                .flatMap(claimed -> trail.downloaded(claimed, now)
                                                        .thenReturn(claimed)))
                                        .map(claimed -> new Download(
                                                        bytes,
                                                        claimed.format().contentType(),
                                                        "audit-" + claimed.jobId() + "."
                                                                + claimed.format().extension()
                                                ))
                                        .doOnSuccess(ignored -> metrics.downloaded()));
                    });
        });
    }

    private Mono<AuditExportJob> owned(UUID jobId, AuditAuthorizedScope currentScope) {
        return Mono.defer(() -> {
            properties.requireEnabled();
            requireScope(currentScope);
            if (jobId == null) {
                throw AuditExportException.notFound();
            }
            return jobs.findOwned(jobId, currentScope.subjectId())
                    .switchIfEmpty(Mono.error(AuditExportException.notFound()));
        });
    }

    private Mono<Void> cleanup(AuditExportJob job) {
        String artifactRef = job.artifactRef() == null
                ? job.jobId() + ".audx"
                : job.artifactRef();
        return artifacts.delete(job.jobId(), artifactRef)
                .then(Mono.defer(() -> jobs.markArtifactCleaned(job.jobId(), clock.instant())))
                .then()
                .onErrorResume(error -> {
                    metrics.cleanupFailed();
                    return Mono.empty();
                });
    }

    private AuditExportApiDtos.Status statusDto(AuditExportJob job) {
        String downloadUrl = job.status() == AuditExportStatus.COMPLETED
                ? "/api/v1/audit/exports/" + job.jobId() + "/download"
                : null;
        return new AuditExportApiDtos.Status(
                job.jobId(), job.status(), job.format(), job.snapshotAt(), job.rowCount(), job.byteCount(),
                job.failureCode(), downloadUrl, job.createdAt(), job.completedAt(), job.expiresAt()
        );
    }

    private static Map<String, ? extends Collection<String>> parameters(AuditExportApiDtos.Filters filters) {
        if (filters == null) {
            return Map.of();
        }
        Map<String, List<String>> result = new LinkedHashMap<>();
        value(result, "from", filters.from());
        value(result, "to", filters.to());
        values(result, "category", filters.categories());
        values(result, "eventType", filters.eventTypes());
        values(result, "outcome", filters.outcomes());
        values(result, "severity", filters.severities());
        value(result, "actorType", filters.actorType());
        value(result, "actorId", filters.actorId());
        value(result, "initiatorType", filters.initiatorType());
        value(result, "initiatorId", filters.initiatorId());
        value(result, "targetType", filters.targetType());
        value(result, "targetId", filters.targetId());
        value(result, "projectId", filters.projectId());
        value(result, "sourceSystem", filters.sourceSystem());
        value(result, "requestId", filters.requestId());
        value(result, "correlationId", filters.correlationId());
        value(result, "traceId", filters.traceId());
        value(result, "sessionId", filters.sessionId());
        value(result, "taskId", filters.taskId());
        value(result, "runId", filters.runId());
        value(result, "executionId", filters.executionId());
        return Map.copyOf(result);
    }

    private static void values(Map<String, List<String>> target, String key, List<String> values) {
        if (values != null && !values.isEmpty()) {
            target.put(key, List.copyOf(values));
        }
    }

    private static void value(Map<String, List<String>> target, String key, Object value) {
        if (value != null) {
            target.put(key, List.of(value.toString()));
        }
    }

    private static String timezone(String raw) {
        String value = raw == null || raw.isBlank() ? "UTC" : raw.trim();
        try {
            return ZoneId.of(value).getId();
        } catch (RuntimeException exception) {
            throw AuditExportException.invalidRequest();
        }
    }

    private String token() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String digest(String value) {
        try {
            return java.util.HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))
            );
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static void requireScope(AuditAuthorizedScope scope) {
        if (scope == null || scope.mode() != AuditAuthorizedScope.Mode.INSTANCE_ADMIN) {
            throw AuditExportException.notFound();
        }
    }

    public record Download(byte[] bytes, String contentType, String filename) {
        public Download {
            bytes = bytes.clone();
        }

        @Override
        public byte[] bytes() {
            return bytes.clone();
        }
    }
}
