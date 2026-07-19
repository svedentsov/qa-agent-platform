package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.infrastructure.AuditSourceConflictException;
import com.svedentsov.qa.audit.infrastructure.IamAuditBackfillRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

@Service
public class IamAuditBackfillService {

    private final IamAuditBackfillRepository repository;
    private final IamLegacyAuditEventMapper mapper;
    private final AuditEventFactory eventFactory;
    private final AuditEventStore eventStore;
    private final Clock clock;
    private final AuditIamRuntimeCoverageMetrics coverageMetrics;

    @Autowired
    public IamAuditBackfillService(
            IamAuditBackfillRepository repository,
            IamLegacyAuditEventMapper mapper,
            AuditEventFactory eventFactory,
            AuditEventStore eventStore,
            Optional<AuditIamRuntimeCoverageMetrics> coverageMetrics
    ) {
        this(repository, mapper, eventFactory, eventStore, Clock.systemUTC(),
                coverageMetrics.orElse(null));
    }

    public IamAuditBackfillService(
            IamAuditBackfillRepository repository,
            IamLegacyAuditEventMapper mapper,
            AuditEventFactory eventFactory,
            AuditEventStore eventStore
    ) {
        this(repository, mapper, eventFactory, eventStore, Clock.systemUTC(), null);
    }

    IamAuditBackfillService(
            IamAuditBackfillRepository repository,
            IamLegacyAuditEventMapper mapper,
            AuditEventFactory eventFactory,
            AuditEventStore eventStore,
            Clock clock
    ) {
        this(repository, mapper, eventFactory, eventStore, clock, null);
    }

    IamAuditBackfillService(
            IamAuditBackfillRepository repository,
            IamLegacyAuditEventMapper mapper,
            AuditEventFactory eventFactory,
            AuditEventStore eventStore,
            Clock clock,
            AuditIamRuntimeCoverageMetrics coverageMetrics
    ) {
        this.repository = repository;
        this.mapper = mapper;
        this.eventFactory = eventFactory;
        this.eventStore = eventStore;
        this.clock = clock;
        this.coverageMetrics = coverageMetrics;
    }

    /**
     * Runs a bounded snapshot reconciliation. A dry run traverses and maps the
     * same rows as a write run, including existing-source checks, but never
     * calls the canonical store.
     */
    public Mono<IamAuditBackfillReport> run(IamAuditBackfillRequest request) {
        if (request == null) {
            return Mono.error(new IllegalArgumentException("IAM Audit backfill request is required"));
        }
        State state = new State(
                request.checkpoint() == null ? null : request.checkpoint().lastProcessed()
        );
        if (request.checkpoint() != null) {
            return processBatch(request, request.checkpoint().upperBound(), state);
        }
        return repository.highWatermark()
                .flatMap(upperBound -> processBatch(request, upperBound, state))
                .switchIfEmpty(Mono.fromSupplier(() -> report(request, null, state, true)));
    }

    private Mono<IamAuditBackfillReport> processBatch(
            IamAuditBackfillRequest request,
            IamAuditBackfillPosition upperBound,
            State state
    ) {
        if (state.batches >= request.maxBatches()) {
            return Mono.just(report(request, upperBound, state, false));
        }
        return repository.loadBatch(state.cursor, upperBound, request.batchSize())
                .collectList()
                .flatMap(rows -> {
                    if (rows.isEmpty()) {
                        return Mono.just(report(request, upperBound, state, true));
                    }
                    state.batches++;
                    state.scannedRows += rows.size();
                    return Flux.fromIterable(rows)
                            .concatMap(row -> processRow(request, row, state))
                            .then(Mono.defer(() -> {
                                state.cursor = rows.getLast().position();
                                boolean exhausted = state.cursor.equals(upperBound)
                                        || rows.size() < request.batchSize();
                                if (exhausted) {
                                    return Mono.just(report(request, upperBound, state, true));
                                }
                                if (state.batches >= request.maxBatches()) {
                                    return Mono.just(report(request, upperBound, state, false));
                                }
                                return processBatch(request, upperBound, state);
                            }));
                });
    }

    private Mono<Void> processRow(
            IamAuditBackfillRequest request,
            IamLegacyAuditRow row,
            State state
    ) {
        IamLegacyAuditEventMapper.MappingResult mapping = mapper.map(row);
        if (!mapping.mapped()) {
            state.unmappableRows++;
            state.unmappableByCode.merge(mapping.unmappableCode(), 1L, Long::sum);
            return Mono.empty();
        }
        state.mappedEvents += mapping.projections().size();
        return Flux.fromIterable(mapping.projections())
                .concatMap(projection -> processProjection(request, row, projection, state))
                .then();
    }

    private Mono<Void> processProjection(
            IamAuditBackfillRequest request,
            IamLegacyAuditRow row,
            IamAuditBackfillProjection projection,
            State state
    ) {
        long sequence = projection.draft().source().sequence();
        return repository.findExistingProvenance(row.id(), sequence)
                .map(provenance -> {
                    countExisting(provenance, state);
                    return true;
                })
                .defaultIfEmpty(false)
                .flatMap(exists -> {
                    if (exists) {
                        return Mono.<Void>empty();
                    }
                    state.eligibleEvents++;
                    if (request.dryRun()) {
                        return Mono.empty();
                    }
                    return Mono.fromSupplier(() -> eventFactory.materializeBackfill(
                                    projection.draft(), projection.trustedContext()
                            ))
                            .flatMap(eventStore::append)
                            .doOnSuccess(ignored -> state.writtenEvents++)
                            .onErrorResume(AuditSourceConflictException.class, ignored -> {
                                state.conflictingEvents++;
                                return Mono.empty();
                            });
                });
    }

    private void countExisting(AuditProvenance provenance, State state) {
        switch (provenance) {
            case NATIVE -> state.skippedNativeEvents++;
            case BACKFILLED_VERIFIED -> state.skippedExistingBackfillEvents++;
            case LEGACY_UNVERIFIED -> state.skippedOtherExistingEvents++;
        }
    }

    private IamAuditBackfillReport report(
            IamAuditBackfillRequest request,
            IamAuditBackfillPosition upperBound,
            State state,
            boolean exhausted
    ) {
        IamAuditBackfillCheckpoint nextCheckpoint = exhausted || upperBound == null
                ? null
                : new IamAuditBackfillCheckpoint(state.cursor, upperBound);
        IamAuditBackfillReport report = new IamAuditBackfillReport(
                clock.instant(), request.dryRun(), exhausted, upperBound, nextCheckpoint,
                state.batches, state.scannedRows, state.mappedEvents, state.eligibleEvents,
                state.writtenEvents, state.skippedNativeEvents,
                state.skippedExistingBackfillEvents, state.skippedOtherExistingEvents,
                state.conflictingEvents, state.unmappableRows,
                Map.copyOf(state.unmappableByCode)
        );
        if (coverageMetrics != null) {
            coverageMetrics.update(report);
        }
        return report;
    }

    private static final class State {

        private IamAuditBackfillPosition cursor;
        private long batches;
        private long scannedRows;
        private long mappedEvents;
        private long eligibleEvents;
        private long writtenEvents;
        private long skippedNativeEvents;
        private long skippedExistingBackfillEvents;
        private long skippedOtherExistingEvents;
        private long conflictingEvents;
        private long unmappableRows;
        private final Map<String, Long> unmappableByCode = new LinkedHashMap<>();

        private State(IamAuditBackfillPosition cursor) {
            this.cursor = cursor;
        }
    }
}
