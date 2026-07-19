package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingClaim;
import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution.AuthorizedSource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Per-tool-call, in-memory authority channel between a server executor and the runtime loop. */
public final class AgentRuntimeValidatedEvidenceCollector {

    public static final String CONTEXT_KEY = "agentRuntimeValidatedEvidenceCollector";

    private final AgentRuntimeCorrelationIds correlation;
    private final Map<String, AgentRuntimeValidatedRetrieval> facts = new LinkedHashMap<>();

    private AgentRuntimeValidatedEvidenceCollector(AgentRuntimeCorrelationIds correlation) {
        this.correlation = requireToolCall(correlation);
    }

    public static AgentRuntimeState attach(
            AgentRuntimeState state,
            AgentRuntimeCorrelationIds correlation
    ) {
        AgentRuntimeState current = Objects.requireNonNull(state, "state");
        AgentContext currentContext = Objects.requireNonNull(current.context(), "state.context");
        Map<String, Object> payload = new LinkedHashMap<>(currentContext.payload());
        payload.put(CONTEXT_KEY, new AgentRuntimeValidatedEvidenceCollector(correlation));
        AgentContext nextContext = new AgentContext(
                currentContext.sessionId(),
                currentContext.traceId(),
                payload
        );
        return new AgentRuntimeState(
                current.request(),
                nextContext,
                current.catalog(),
                current.observations(),
                current.iteration()
        );
    }

    public static AgentRuntimeValidatedEvidenceCollector from(AgentRuntimeState state) {
        if (state == null || state.context() == null || state.context().payload() == null) {
            return null;
        }
        Object value = state.context().payload().get(CONTEXT_KEY);
        return value instanceof AgentRuntimeValidatedEvidenceCollector collector ? collector : null;
    }

    /**
     * Records only an already authorized handle. Correlation is read from the typed runtime
     * envelope and must match the collector's exact run/tool call.
     */
    public static boolean recordAuthorized(
            AgentRuntimeState state,
            AuthorizedSource authorizedSource,
            String chunkId,
            String excerpt,
            EvidenceRetrievalMethod retrievalMethod,
            Double score,
            Map<String, Object> metadata
    ) {
        AgentRuntimeValidatedEvidenceCollector collector = from(state);
        if (collector == null) {
            return false;
        }
        AgentRuntimeCorrelationIds correlation = state == null
                ? null
                : AgentRuntimeCorrelationIds.from(state.context());
        collector.record(
                correlation,
                new AgentRuntimeValidatedRetrieval(
                        authorizedSource,
                        chunkId,
                        excerpt,
                        retrievalMethod,
                        score,
                        metadata
                )
        );
        return true;
    }

    /**
     * Trusted server adapters may attach already normalized structured claims. Free-form tool
     * metadata is intentionally not inspected for claim, trust, or freshness assertions.
     */
    public static boolean recordAuthorizedWithClaims(
            AgentRuntimeState state,
            AuthorizedSource authorizedSource,
            String chunkId,
            String excerpt,
            EvidenceRetrievalMethod retrievalMethod,
            Double score,
            Map<String, Object> metadata,
            List<GroundingClaim> structuredClaims
    ) {
        AgentRuntimeValidatedEvidenceCollector collector = from(state);
        if (collector == null) {
            return false;
        }
        AgentRuntimeCorrelationIds correlation = state == null
                ? null
                : AgentRuntimeCorrelationIds.from(state.context());
        collector.record(
                correlation,
                new AgentRuntimeValidatedRetrieval(
                        authorizedSource,
                        chunkId,
                        excerpt,
                        retrievalMethod,
                        score,
                        metadata,
                        structuredClaims
                )
        );
        return true;
    }

    public synchronized List<AgentRuntimeValidatedRetrieval> snapshotFor(
            AgentRuntimeCorrelationIds requestedCorrelation
    ) {
        requireMatchingCorrelation(requestedCorrelation);
        return List.copyOf(facts.values());
    }

    private synchronized void record(
            AgentRuntimeCorrelationIds requestedCorrelation,
            AgentRuntimeValidatedRetrieval retrieval
    ) {
        requireMatchingCorrelation(requestedCorrelation);
        AgentRuntimeValidatedRetrieval value = Objects.requireNonNull(retrieval, "retrieval");
        facts.putIfAbsent(value.factKey(), value);
    }

    private void requireMatchingCorrelation(AgentRuntimeCorrelationIds requestedCorrelation) {
        AgentRuntimeCorrelationIds requested = requireToolCall(requestedCorrelation);
        if (!correlation.equals(requested)) {
            throw new IllegalArgumentException(
                    "Validated evidence collector cannot cross runtime run/tool-call boundaries"
            );
        }
    }

    private static AgentRuntimeCorrelationIds requireToolCall(AgentRuntimeCorrelationIds correlation) {
        AgentRuntimeCorrelationIds value = Objects.requireNonNull(correlation, "correlation");
        if (value.toolCallId() == null) {
            throw new IllegalArgumentException("Validated evidence requires an authoritative toolCallId");
        }
        return value;
    }
}
