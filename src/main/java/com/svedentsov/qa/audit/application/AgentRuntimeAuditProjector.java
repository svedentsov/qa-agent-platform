package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.infrastructure.AgentRuntimeAuditProjectionRepository;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Idempotent projector from the append-only native runtime transcript. */
@Service
public class AgentRuntimeAuditProjector {

    private final AgentRuntimeAuditProjectionRepository repository;
    private final AgentRuntimeAuditEventMapper mapper;
    private final AuditEventFactory eventFactory;
    private final AuditEventStore eventStore;

    public AgentRuntimeAuditProjector(
            AgentRuntimeAuditProjectionRepository repository,
            AgentRuntimeAuditEventMapper mapper,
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
                .concatMap(row -> Flux.fromIterable(mapper.map(row))
                        .concatMap(projection -> eventStore.append(eventFactory.materializeProjection(
                                        projection.draft(), projection.trustedContext()))
                                .thenReturn(projection))
                        .count()
                        .map(events -> new ProjectionResult(1, events)))
                .reduce(ProjectionResult.empty(), ProjectionResult::plus);
    }

    public record ProjectionResult(long sourceRecords, long canonicalEvents) {

        public static ProjectionResult empty() {
            return new ProjectionResult(0, 0);
        }

        public ProjectionResult plus(ProjectionResult other) {
            return new ProjectionResult(
                    sourceRecords + other.sourceRecords,
                    canonicalEvents + other.canonicalEvents
            );
        }
    }
}
