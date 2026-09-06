package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.PROFILE_READ;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorHistoryContracts.*;

/**
 * A single bounded cursor over existing profile history and diagnostic manifests; no execution commands.
 */
@Service
public final class PushEvaluatorHistoryService {
    private static final Comparator<Entry> ORDER = Comparator.comparing(Entry::occurredAt)
        // PostgreSQL UUID ordering is unsigned; UUID.compareTo uses signed longs.
        .thenComparing(entry -> entry.runId().toString()).reversed();
    private final PushProjectScopeAuthorizer projects;
    private final PushPermissionPort permissions;
    private final PushEvaluatorExecutionHistoryPort profiles;
    private final PushEvaluatorDiagnosticHistoryPort diagnostics;
    private final TransactionalOperator reads;

    public PushEvaluatorHistoryService(PushProjectScopeAuthorizer projects, PushPermissionPort permissions,
                                       PushEvaluatorExecutionHistoryPort profiles, PushEvaluatorDiagnosticHistoryPort diagnostics,
                                       ReactiveTransactionManager transactions) {
        this.projects = projects;
        this.permissions = permissions;
        this.profiles = profiles;
        this.diagnostics = diagnostics;
        var definition = new DefaultTransactionDefinition();
        definition.setReadOnly(true);
        definition.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        reads = TransactionalOperator.create(transactions, definition);
    }

    public record Request(UUID projectId, String evaluatorCode, Integer version, UUID versionId, String status,
                          String type, UUID profileId, UUID runId, Instant from, Instant to, String cursor, int limit) {
    }

    public Mono<Page> list(Request request) {
        return Mono.defer(() -> {
            var query = normalize(request);
            var scope = fingerprint(query);
            var cursor = decode(query.cursor(), scope);
            return projects.requireProjectAccess(query.projectId()).then(permissions.require(PROFILE_READ))
                .then(Mono.defer(() -> {
                    boolean profile = !"EVALUATOR_TEST".equals(query.type())
                        && (query.status() == null || PROFILE_STATUSES.contains(query.status()));
                    boolean diagnostic = !"PROFILE".equals(query.type()) && query.profileId() == null
                        && (query.status() == null || TEST_STATUSES.contains(query.status()));
                    var profileQuery = new PushEvaluatorExecutionHistoryPort.ExecutionQuery(query.projectId(), query.evaluatorCode(),
                        query.version(), query.status(), null, query.profileId(), query.runId(), query.from(), query.to(),
                        cursor == null ? null : cursor.time(), cursor == null ? null : cursor.runId(), query.limit() + 1, query.versionId());
                    var diagnosticQuery = new PushEvaluatorDiagnosticHistoryPort.Query(query.projectId(), query.evaluatorCode(),
                        query.version(), query.versionId(), query.status(), query.runId(), query.from(), query.to(),
                        cursor == null ? null : cursor.time(), cursor == null ? null : cursor.runId(), query.limit() + 1);
                    return Flux.concat(
                            profile ? profiles.list(profileQuery).take(query.limit() + 2L).map(Entry::from) : Flux.empty(),
                            diagnostic ? diagnostics.list(diagnosticQuery).take(query.limit() + 2L).map(Entry::from) : Flux.empty())
                        .collectList().map(entries -> page(query, scope, cursor, entries)).as(reads::transactional);
                }));
        });
    }

    private static Page page(Request query, String scope, Coordinate cursor, List<Entry> source) {
        var ids = new HashSet<UUID>();
        var counts = new EnumMap<EntryType, Integer>(EntryType.class);
        for (var entry : source) {
            if (!query.projectId().equals(entry.projectId()) || !query.evaluatorCode().equals(entry.evaluatorCode())
                || query.version() != null && query.version() != entry.evaluatorVersion()
                || query.versionId() != null && !query.versionId().equals(entry.evaluatorVersionId())
                || query.status() != null && !query.status().equals(entry.status())
                || query.runId() != null && !query.runId().equals(entry.runId())
                || query.profileId() != null && (entry.profileExecution() == null || !query.profileId().equals(entry.profileExecution().profileId()))
                || query.from() != null && entry.occurredAt().isBefore(query.from())
                || query.to() != null && !entry.occurredAt().isBefore(query.to())
                || cursor != null && (entry.occurredAt().isAfter(cursor.time()) || entry.occurredAt().equals(cursor.time())
                && entry.runId().toString().compareTo(cursor.runId().toString()) >= 0)
                || !ids.add(entry.runId()) || counts.merge(entry.entryType(), 1, Integer::sum) > query.limit() + 1) {
                throw new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT, "PUSH_EVALUATOR_HISTORY_IDENTITY_CONFLICT");
            }
        }
        var sorted = source.stream().sorted(ORDER).toList();
        boolean more = sorted.size() > query.limit();
        var items = more ? sorted.subList(0, query.limit()) : sorted;
        var last = items.isEmpty() ? null : items.getLast();
        return new Page(SCHEMA_VERSION, query.projectId(), query.evaluatorCode(), items,
            more ? encode(scope, last.occurredAt(), last.runId()) : null, query.limit());
    }

    private static Request normalize(Request value) {
        try {
            Objects.requireNonNull(value.projectId());
            var code = com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.evaluatorCode(value.evaluatorCode());
            var status = value.status() == null || value.status().isBlank() ? null : value.status().trim().toUpperCase(Locale.ROOT);
            var type = value.type() == null || value.type().isBlank() ? "ALL" : value.type().trim().toUpperCase(Locale.ROOT);
            if (value.limit() < 1 || value.limit() > 100 || value.version() != null && value.version() < 1
                || status != null && !PROFILE_STATUSES.contains(status) && !TEST_STATUSES.contains(status)
                || !Set.of("ALL", "PROFILE", "EVALUATOR_TEST").contains(type)
                || value.from() != null && value.to() != null && !value.from().isBefore(value.to())
                || "EVALUATOR_TEST".equals(type) && value.profileId() != null) throw new IllegalArgumentException();
            return new Request(value.projectId(), code, value.version(), value.versionId(), status, type, value.profileId(), value.runId(),
                value.from(), value.to(), value.cursor(), value.limit());
        } catch (IllegalArgumentException | NullPointerException error) {
            throw badRequest();
        }
    }

    private record Coordinate(Instant time, UUID runId) {
    }

    private static String fingerprint(Request query) {
        String identity = String.join("|", "history-v1", query.projectId().toString(), query.evaluatorCode(),
            Objects.toString(query.version(), ""), Objects.toString(query.versionId(), ""), Objects.toString(query.status(), ""), query.type(),
            Objects.toString(query.profileId(), ""), Objects.toString(query.runId(), ""), Objects.toString(query.from(), ""), Objects.toString(query.to(), ""));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String encode(String scope, Instant time, UUID runId) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(("1|" + scope + "|" + time + "|" + runId).getBytes(StandardCharsets.UTF_8));
    }

    private static Coordinate decode(String value, String scope) {
        if (value == null) return null;
        try {
            if (value.length() > 512) throw new IllegalArgumentException();
            String[] parts = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8).split("\\|", -1);
            if (parts.length != 4 || !"1".equals(parts[0]) || !scope.equals(parts[1]))
                throw new IllegalArgumentException();
            return new Coordinate(Instant.parse(parts[2]), UUID.fromString(parts[3]));
        } catch (RuntimeException error) {
            throw badRequest();
        }
    }

    private static PushQualityFailure badRequest() {
        return new PushQualityFailure(PushQualityFailure.FailureKind.BAD_REQUEST, "PUSH_EVALUATOR_HISTORY_QUERY_INVALID");
    }
}
