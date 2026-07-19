package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.grounding.CitationQueryPort;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingCitation;
import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution.AuthorizedSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Append-only evidence boundary. Callers must supply a SourceHandle returned by the authorized
 * resolver; source identity, version and content hash are never accepted from tool arguments.
 */
@Service
public class AgentRuntimeEvidenceLedgerService implements
        EvidenceAppendPort,
        EvidenceQueryPort,
        CitationLinkPort,
        CitationQueryPort {

    private final AgentRuntimeEvidenceRepository repository;
    private final TransactionalOperator transactionalOperator;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;
    private final OrchestrationTelemetry telemetry;

    public AgentRuntimeEvidenceLedgerService(AgentRuntimeEvidenceRepository repository) {
        this(
                repository,
                null,
                new SystemOrchestrationTimeSource(),
                new SystemOrchestrationIdSource(),
                OrchestrationTelemetry.noop());
    }

    public AgentRuntimeEvidenceLedgerService(
            AgentRuntimeEvidenceRepository repository,
            ReactiveTransactionManager transactionManager
    ) {
        this(
                repository,
                transactionManager,
                new SystemOrchestrationTimeSource(),
                new SystemOrchestrationIdSource(),
                OrchestrationTelemetry.noop());
    }

    AgentRuntimeEvidenceLedgerService(
            AgentRuntimeEvidenceRepository repository,
            ReactiveTransactionManager transactionManager,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        this(repository, transactionManager, timeSource, idSource, OrchestrationTelemetry.noop());
    }

    @Autowired
    AgentRuntimeEvidenceLedgerService(
            AgentRuntimeEvidenceRepository repository,
            ReactiveTransactionManager transactionManager,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource,
            OrchestrationTelemetry telemetry
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.transactionalOperator = transactionManager == null
                ? null
                : TransactionalOperator.create(transactionManager);
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
        this.telemetry = Objects.requireNonNull(telemetry, "telemetry");
    }

    @Override
    public Mono<AgentRuntimeEvidenceRecord> appendAuthorized(
            AuthorizedSource authorizedSource,
            AgentRuntimeEvidenceDraft draft
    ) {
        return appendAuthorizedBatch(List.of(new AgentRuntimeAuthorizedEvidenceAppend(
                        authorizedSource,
                        draft
                )))
                .map(List::getFirst);
    }

    /** Every citation of one successful tool result commits in one reactive transaction. */
    @Override
    public Mono<List<AgentRuntimeEvidenceRecord>> appendAuthorizedBatch(
            List<AgentRuntimeAuthorizedEvidenceAppend> batch
    ) {
        Mono<List<AgentRuntimeEvidenceRecord>> operation = Mono.defer(() -> {
            List<AgentRuntimeAuthorizedEvidenceAppend> requested = List.copyOf(
                    Objects.requireNonNull(batch, "batch")
            );
            if (requested.isEmpty()) {
                return Mono.error(new IllegalArgumentException("Evidence batch must not be empty"));
            }
            Instant recordedAt = timeSource.now();
            List<AgentRuntimeEvidenceInsert> inserts = requested.stream()
                    .map(item -> toInsert(item, recordedAt))
                    .toList();
            boolean hasStructuredClaims = requested.stream()
                    .anyMatch(item -> !item.structuredClaims().isEmpty());
            return Flux.range(0, inserts.size())
                    .concatMap(index -> repository.append(inserts.get(index))
                            .switchIfEmpty(Mono.error(new IllegalStateException(
                                    "Evidence append returned no record"
                            )))
                            .flatMap(record -> requested.get(index).structuredClaims().isEmpty()
                                    ? Mono.just(record)
                                    : repository.appendStructuredClaims(
                                            record.evidenceId(),
                                            requested.get(index).structuredClaims()
                                    ).thenReturn(record)))
                    .collectList()
                    .flatMap(records -> hasStructuredClaims
                            ? Flux.fromIterable(records)
                            .concatMap(record -> repository.findById(record.evidenceId()))
                            .collectList()
                            : Mono.just(records))
                    .flatMap(records -> validateBatchResult(inserts, records));
        });
        Mono<List<AgentRuntimeEvidenceRecord>> persisted = transactionalOperator == null
                ? operation
                : transactionalOperator.transactional(operation);
        return telemetry.observeMono(
                OrchestrationTelemetry.Operation.EVIDENCE_WRITE,
                evidenceCorrelation(batch),
                persisted
        );
    }

    @Transactional(readOnly = true)
    @Override
    public Flux<AgentRuntimeEvidenceRecord> evidenceForRun(UUID runId) {
        return repository.findByRun(Objects.requireNonNull(runId, "runId"));
    }

    @Transactional(readOnly = true)
    @Override
    public Mono<Boolean> hasEvidenceForRun(UUID runId) {
        return repository.findByRun(Objects.requireNonNull(runId, "runId"))
                .next()
                .hasElement();
    }

    @Transactional(readOnly = true)
    @Override
    public Mono<Boolean> hasEvidenceForRun(AgentRuntimeCorrelationIds correlation) {
        AgentRuntimeCorrelationIds ids = Objects.requireNonNull(correlation, "correlation");
        return repository.findByCoordinates(
                        ids.runId(),
                        ids.sessionId(),
                        ids.branchId(),
                        ids.turnId()
                )
                .next()
                .hasElement();
    }

    /**
     * Resolves only caller-selected evidence from the exact authoritative runtime coordinates.
     * Input order is retained; missing or wrong-coordinate ids are intentionally absent so the
     * grounded-final gate can fail closed instead of silently citing every fact in the run.
     */
    @Transactional(readOnly = true)
    @Override
    public Mono<List<AgentRuntimeEvidenceRecord>> evidenceForSelection(
            AgentRuntimeCorrelationIds correlation,
            List<UUID> evidenceIds
    ) {
        return Mono.defer(() -> {
            AgentRuntimeCorrelationIds ids = Objects.requireNonNull(correlation, "correlation");
            List<UUID> requested = normalizedEvidenceIds(evidenceIds);
            if (requested.isEmpty()) {
                return Mono.just(List.of());
            }
            return repository.findByCoordinates(
                            ids.runId(),
                            ids.sessionId(),
                            ids.branchId(),
                            ids.turnId()
                    )
                    .collectMap(AgentRuntimeEvidenceRecord::evidenceId, value -> value, LinkedHashMap::new)
                    .map(found -> requested.stream()
                            .map(found::get)
                            .filter(Objects::nonNull)
                            .toList());
        });
    }

    @Transactional
    public Mono<List<AgentRuntimeCitation>> linkCitations(
            UUID assistantMessageId,
            List<AgentRuntimeEvidenceRecord> evidence
    ) {
        UUID messageId = Objects.requireNonNull(assistantMessageId, "assistantMessageId");
        List<AgentRuntimeEvidenceRecord> records = List.copyOf(evidence == null ? List.of() : evidence);
        rejectDuplicateEvidence(records);
        return Flux.fromIterable(records)
                .index()
                .concatMap(indexed -> repository.linkCitation(
                        messageId,
                        Objects.requireNonNull(indexed.getT2(), "evidence record").evidenceId(),
                        Math.toIntExact(indexed.getT1())
                ))
                .collectList();
    }

    @Transactional
    public Mono<List<AgentRuntimeCitation>> linkSelectedCitations(
            UUID assistantMessageId,
            AgentRuntimeCorrelationIds correlation,
            List<UUID> evidenceIds
    ) {
        List<UUID> requested = normalizedEvidenceIds(evidenceIds);
        return evidenceForSelection(correlation, requested)
                .flatMap(records -> {
                    List<UUID> resolved = records.stream()
                            .map(AgentRuntimeEvidenceRecord::evidenceId)
                            .toList();
                    if (!resolved.equals(requested)) {
                        return Mono.error(new IllegalArgumentException(
                                "Selected evidence does not belong to the authoritative runtime coordinates"
                        ));
                    }
                    return linkCitations(assistantMessageId, records);
                });
    }

    @Transactional(readOnly = true)
    public Flux<AgentRuntimeCitation> citationsForMessage(UUID assistantMessageId) {
        return repository.findCitations(Objects.requireNonNull(assistantMessageId, "assistantMessageId"));
    }

    @Transactional(readOnly = true)
    public Flux<AgentRuntimeCitation> citationsForMessages(List<UUID> assistantMessageIds) {
        List<UUID> messageIds = normalizedMessageIds(assistantMessageIds);
        return repository.findCitations(messageIds);
    }

    @Override
    public Mono<List<GroundingCitation>> linkEvidenceCitations(
            UUID assistantMessageId,
            List<AgentRuntimeEvidenceRecord> evidence
    ) {
        return linkCitations(assistantMessageId, evidence)
                .map(values -> values.stream()
                        .map(AgentRuntimeGroundingCitationAdapter::toGrounding)
                        .toList());
    }

    @Override
    public Mono<List<GroundingCitation>> linkSelectedEvidenceCitations(
            UUID assistantMessageId,
            AgentRuntimeCorrelationIds correlation,
            List<UUID> evidenceIds
    ) {
        return linkSelectedCitations(assistantMessageId, correlation, evidenceIds)
                .map(values -> values.stream()
                        .map(AgentRuntimeGroundingCitationAdapter::toGrounding)
                        .toList());
    }

    @Override
    public Flux<GroundingCitation> groundingCitationsForMessage(UUID assistantMessageId) {
        return citationsForMessage(assistantMessageId)
                .map(AgentRuntimeGroundingCitationAdapter::toGrounding);
    }

    @Override
    public Flux<GroundingCitation> groundingCitationsForMessages(List<UUID> assistantMessageIds) {
        return citationsForMessages(assistantMessageIds)
                .map(AgentRuntimeGroundingCitationAdapter::toGrounding);
    }

    private static AuthorizedSource requireReadySource(AuthorizedSource source) {
        AuthorizedSource handle = Objects.requireNonNull(source, "authorizedSource");
        if (!handle.ready()) {
            throw new IllegalArgumentException("Evidence can only be recorded for a READY source version");
        }
        return handle;
    }

    private AgentRuntimeEvidenceInsert toInsert(
            AgentRuntimeAuthorizedEvidenceAppend item,
            Instant recordedAt
    ) {
        AgentRuntimeAuthorizedEvidenceAppend requested = Objects.requireNonNull(item, "batch item");
        AuthorizedSource source = requireReadySource(requested.authorizedSource());
        AgentRuntimeEvidenceDraft evidence = requested.draft();
        return new AgentRuntimeEvidenceInsert(
                idSource.next("agent-runtime-evidence"),
                evidence.runId(),
                evidence.sessionId(),
                evidence.branchId(),
                evidence.turnId(),
                evidence.toolCallId(),
                evidence.iteration(),
                source.sourceId(),
                source.versionId(),
                evidence.chunkId(),
                source.contentHash(),
                evidence.excerpt(),
                sha256(evidence.excerpt()),
                evidence.retrievalMethod(),
                evidence.score(),
                evidenceMetadata(source, evidence.metadata()),
                recordedAt
        );
    }

    private static Map<String, Object> evidenceMetadata(
            AuthorizedSource source,
            Map<String, Object> metadata
    ) {
        Map<String, Object> snapshot = new LinkedHashMap<>(metadata == null ? Map.of() : metadata);
        snapshot.put("sourceDisplayName", source.displayName());
        return java.util.Collections.unmodifiableMap(snapshot);
    }

    private static Mono<List<AgentRuntimeEvidenceRecord>> validateBatchResult(
            List<AgentRuntimeEvidenceInsert> inserts,
            List<AgentRuntimeEvidenceRecord> records
    ) {
        if (records.size() != inserts.size()) {
            return Mono.error(new IllegalStateException(
                    "Evidence batch did not commit every requested fact"
            ));
        }
        for (int index = 0; index < inserts.size(); index++) {
            AgentRuntimeEvidenceInsert insert = inserts.get(index);
            AgentRuntimeEvidenceRecord record = records.get(index);
            if (record == null
                    || !Objects.equals(record.runId(), insert.runId())
                    || !Objects.equals(record.sessionId(), insert.sessionId())
                    || !Objects.equals(record.branchId(), insert.branchId())
                    || !Objects.equals(record.turnId(), insert.turnId())
                    || !Objects.equals(record.toolCallId(), insert.toolCallId())
                    || record.iteration() != insert.iteration()
                    || !Objects.equals(record.sourceId(), insert.sourceId())
                    || !Objects.equals(record.versionId(), insert.versionId())
                    || !Objects.equals(record.chunkId(), insert.chunkId())
                    || !Objects.equals(record.contentHash(), insert.contentHash())
                    || !Objects.equals(record.excerpt(), insert.excerpt())
                    || !Objects.equals(record.excerptHash(), insert.excerptHash())
                    || record.retrievalMethod() != insert.retrievalMethod()
                    || !Objects.equals(record.score(), insert.score())
                    || !Objects.equals(record.metadata(), insert.metadata())) {
                return Mono.error(new EvidenceIdempotencyConflictException());
            }
        }
        return Mono.just(List.copyOf(records));
    }

    private static void rejectDuplicateEvidence(List<AgentRuntimeEvidenceRecord> evidence) {
        Set<UUID> ids = new HashSet<>();
        for (AgentRuntimeEvidenceRecord record : evidence) {
            AgentRuntimeEvidenceRecord value = Objects.requireNonNull(record, "evidence record");
            if (!ids.add(value.evidenceId())) {
                throw new IllegalArgumentException("Duplicate evidence cannot be linked twice: " + value.evidenceId());
            }
        }
    }

    private static List<UUID> normalizedEvidenceIds(List<UUID> evidenceIds) {
        List<UUID> values = List.copyOf(evidenceIds == null ? List.of() : evidenceIds);
        Set<UUID> distinct = new HashSet<>();
        for (UUID evidenceId : values) {
            UUID value = Objects.requireNonNull(evidenceId, "evidenceId");
            if (!distinct.add(value)) {
                throw new IllegalArgumentException("Duplicate evidence id in final manifest: " + value);
            }
        }
        return values;
    }

    private static List<UUID> normalizedMessageIds(List<UUID> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return List.of();
        }
        java.util.LinkedHashSet<UUID> distinct = new java.util.LinkedHashSet<>();
        for (UUID messageId : messageIds) {
            distinct.add(Objects.requireNonNull(messageId, "assistantMessageId"));
        }
        return List.copyOf(distinct);
    }

    private static String evidenceCorrelation(List<AgentRuntimeAuthorizedEvidenceAppend> batch) {
        if (batch == null || batch.isEmpty() || batch.getFirst() == null || batch.getFirst().draft() == null) {
            return null;
        }
        UUID runId = batch.getFirst().draft().runId();
        return runId == null ? null : runId.toString();
    }

    static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return java.util.HexFormat.of().formatHex(
                    digest.digest(value.getBytes(StandardCharsets.UTF_8))
            );
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }
}
