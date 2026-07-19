package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.infrastructure.AssistantTurnAuditProjectionRepository;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/** Idempotent projector from terminal assistant stream failures to canonical Audit events. */
@Service
public class AssistantTurnAuditProjector {

    private final AssistantTurnAuditProjectionRepository repository;
    private final AssistantTurnAuditEventMapper mapper;
    private final AuditEventFactory eventFactory;
    private final AuditEventStore eventStore;

    public AssistantTurnAuditProjector(
            AssistantTurnAuditProjectionRepository repository,
            AssistantTurnAuditEventMapper mapper,
            AuditEventFactory eventFactory,
            AuditEventStore eventStore
    ) {
        this.repository = repository;
        this.mapper = mapper;
        this.eventFactory = eventFactory;
        this.eventStore = eventStore;
    }

    public Mono<ProjectionResult> projectBatch(int limit) {
        return repository.findUnprojected(limit)
                .concatMap(row -> {
                    AssistantTurnAuditProjection projection = mapper.map(row);
                    return eventStore.append(eventFactory.materializeProjection(
                                    projection.draft(), projection.trustedContext()))
                            .thenReturn(new ProjectionResult(1, 1));
                })
                .reduce(ProjectionResult.empty(), ProjectionResult::plus);
    }

    public record ProjectionResult(long sourceRecords, long canonicalEvents) {
        static ProjectionResult empty() {
            return new ProjectionResult(0, 0);
        }

        ProjectionResult plus(ProjectionResult other) {
            return new ProjectionResult(
                    sourceRecords + other.sourceRecords,
                    canonicalEvents + other.canonicalEvents
            );
        }
    }
}
