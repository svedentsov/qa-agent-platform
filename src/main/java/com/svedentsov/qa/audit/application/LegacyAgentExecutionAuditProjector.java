package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.infrastructure.LegacyAgentExecutionAuditProjectionRepository;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

@Service
public class LegacyAgentExecutionAuditProjector {

    private final LegacyAgentExecutionAuditProjectionRepository repository;
    private final LegacyAgentExecutionAuditEventMapper mapper;
    private final AuditEventFactory eventFactory;
    private final AuditEventStore eventStore;

    public LegacyAgentExecutionAuditProjector(
            LegacyAgentExecutionAuditProjectionRepository repository,
            LegacyAgentExecutionAuditEventMapper mapper,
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
                .concatMap(row -> {
                    AgentRuntimeAuditProjection projection = mapper.map(row);
                    return eventStore.append(eventFactory.materializeProjection(
                            projection.draft(), projection.trustedContext()
                    )).thenReturn(1L);
                })
                .reduce(0L, Long::sum);
    }
}
