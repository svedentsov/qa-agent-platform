package com.svedentsov.qa.orchestration.runtime.source.tool;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** Protected audit boundary for late source-tool authorization decisions. */
@FunctionalInterface
public interface SourceToolAccessAuditTrail {

    Mono<Void> sourceReadDenied(
            SourceToolName tool,
            AgentRuntimeCorrelationIds correlation,
            UUID sourceId
    );
}
