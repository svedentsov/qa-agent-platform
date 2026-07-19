package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.audit.entity.AgentOpsAuditEvent;
import com.svedentsov.qa.audit.application.AgentOpsCanonicalAuditMapper;
import com.svedentsov.qa.audit.application.AgentRuntimeAuditProjection;
import com.svedentsov.qa.audit.application.AuditEventWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditScopeType;
import com.svedentsov.qa.audit.infrastructure.AgentOpsAuditProjectionRow;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.UUID;

@Component
public class DefaultAgentOpsCanonicalAuditProducer implements AgentOpsCanonicalAuditProducer {

    private final AgentOpsCanonicalAuditMapper mapper;
    private final AuditTrustedContextResolver contextResolver;
    private final AuditEventWriter eventWriter;
    private final Clock clock;
    private final Counter emitted;
    private final Counter skipped;

    public DefaultAgentOpsCanonicalAuditProducer(
            AgentOpsCanonicalAuditMapper mapper,
            AuditTrustedContextResolver contextResolver,
            AuditEventWriter eventWriter,
            Clock clock,
            MeterRegistry meterRegistry
    ) {
        this.mapper = mapper;
        this.contextResolver = contextResolver;
        this.eventWriter = eventWriter;
        this.clock = clock;
        this.emitted = meterRegistry.counter("audit.agentops.producer.emitted");
        this.skipped = meterRegistry.counter("audit.agentops.producer.unsupported");
    }

    @Override
    public Mono<Void> emit(AgentOpsAuditEvent sourceEvent) {
        return Mono.defer(() -> {
            AgentOpsAuditProjectionRow row = row(sourceEvent);
            if (!mapper.supports(row)) {
                skipped.increment();
                return Mono.empty();
            }
            if (row.id() == null || row.entityId() == null) {
                return Mono.error(new IllegalStateException(
                        "Supported AgentOps Audit event requires persisted source and entity identifiers"
                ));
            }
            AuditResourceScope scope = row.projectId() == null
                    ? AuditResourceScope.instance()
                    : new AuditResourceScope(
                            AuditScopeType.PROJECT, row.projectId().toString(), null, row.projectId()
                    );
            AuditCorrelation correlation = new AuditCorrelation(
                    null, row.entityId().toString(), null, null, null, null,
                    null, null, null, null, row.entityId(), null, null, null, null
            );
            return contextResolver.currentIdentity(scope, correlation, null, null)
                    .flatMap(context -> Mono.justOrEmpty(mapper.mapNative(row, context)))
                    .switchIfEmpty(Mono.error(new IllegalStateException(
                            "Supported AgentOps Audit event did not produce a canonical mapping"
                    )))
                    .flatMap(this::append)
                    .doOnSuccess(ignored -> emitted.increment());
        });
    }

    private Mono<Void> append(AgentRuntimeAuditProjection projection) {
        return eventWriter.append(projection.draft(), projection.trustedContext());
    }

    private AgentOpsAuditProjectionRow row(AgentOpsAuditEvent event) {
        if (event == null) {
            return null;
        }
        return new AgentOpsAuditProjectionRow(
                event.getId(),
                event.getProjectId(),
                event.getEntityType(),
                event.getEntityId(),
                event.getAction(),
                event.getCreatedAt() == null ? clock.instant() : event.getCreatedAt().toInstant()
        );
    }
}
