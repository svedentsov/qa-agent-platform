package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.infrastructure.AgentOpsAuditProjectionRepository;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

@Service
public class AgentOpsLegacyAuditProjector {

    private final AgentOpsAuditProjectionRepository repository;
    private final AgentOpsCanonicalAuditMapper mapper;
    private final AuditEventFactory eventFactory;
    private final AuditEventStore eventStore;

    public AgentOpsLegacyAuditProjector(
            AgentOpsAuditProjectionRepository repository,
            AgentOpsCanonicalAuditMapper mapper,
            AuditEventFactory eventFactory,
            AuditEventStore eventStore
    ) {
        this.repository = repository;
        this.mapper = mapper;
        this.eventFactory = eventFactory;
        this.eventStore = eventStore;
    }

    public Mono<Long> projectBatch(int limit) {
        return repository.findUnprojected(limit)
                .concatMap(row -> Mono.justOrEmpty(mapper.mapLegacy(row))
                        .flatMap(projection -> eventStore.append(eventFactory.materializeProjection(
                                        projection.draft(), projection.trustedContext()))
                                .thenReturn(1L)))
                .reduce(0L, Long::sum);
    }
}
