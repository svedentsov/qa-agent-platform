package com.svedentsov.qa.orchestration.runtime.evidence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.grounding.AssessmentOrigin;
import com.svedentsov.qa.orchestration.runtime.grounding.ContradictionAssessment;
import com.svedentsov.qa.orchestration.runtime.grounding.ContradictionReason;
import com.svedentsov.qa.orchestration.runtime.grounding.ContradictionStatus;
import com.svedentsov.qa.orchestration.runtime.grounding.FreshnessAssessment;
import com.svedentsov.qa.orchestration.runtime.grounding.FreshnessStatus;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingAssessment;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingClaim;
import com.svedentsov.qa.orchestration.runtime.grounding.TrustAssessment;
import com.svedentsov.qa.orchestration.runtime.grounding.TrustBasis;
import com.svedentsov.qa.orchestration.runtime.grounding.TrustStatus;
import io.r2dbc.spi.Row;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Repository
class AgentRuntimeEvidenceRepository {

    private static final TypeReference<Map<String, Object>> JSON_MAP = new TypeReference<>() {
    };

    private static final String EVIDENCE_COLUMNS = """
            evidence.evidence_id, evidence.run_id, evidence.session_id, evidence.branch_id,
            evidence.turn_id, evidence.tool_call_id, evidence.iteration,
            evidence.source_id, evidence.version_id, evidence.chunk_id, evidence.content_hash,
            evidence.excerpt, evidence.excerpt_hash, evidence.retrieval_method, evidence.score,
            evidence.metadata::text AS metadata_json, evidence.recorded_at,
            evidence.effective_trust_basis, evidence.effective_trust_status,
            evidence.effective_authorized, evidence.effective_integrity_verified,
            evidence.effective_freshness_status, evidence.effective_freshness_as_of,
            evidence.effective_freshness_valid_until, evidence.effective_contradiction_status,
            evidence.effective_contradiction_reason, evidence.assessment_origin,
            evidence.assessment_created_at
            """;

    private static final String EVIDENCE_FROM = " FROM agent_runtime_grounding_evidence evidence ";

    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;
    private final OrchestrationIdSource idSource;

    AgentRuntimeEvidenceRepository(DatabaseClient databaseClient, ObjectMapper objectMapper) {
        this(databaseClient, objectMapper, new SystemOrchestrationIdSource());
    }

    @Autowired
    AgentRuntimeEvidenceRepository(
            DatabaseClient databaseClient,
            ObjectMapper objectMapper,
            OrchestrationIdSource idSource
    ) {
        this.databaseClient = databaseClient;
        this.objectMapper = objectMapper;
        this.idSource = java.util.Objects.requireNonNull(idSource, "idSource");
    }

    Mono<AgentRuntimeEvidenceRecord> append(AgentRuntimeEvidenceInsert insert) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        INSERT INTO agent_runtime_evidence (
                            evidence_id, run_id, session_id, branch_id, turn_id, tool_call_id,
                            iteration, source_id, version_id, chunk_id, content_hash, excerpt,
                            excerpt_hash, retrieval_method, score, acl_decision, metadata, recorded_at
                        ) VALUES (
                            :evidenceId, :runId, :sessionId, :branchId, :turnId, :toolCallId,
                            :iteration, :sourceId, :versionId, :chunkId, :contentHash, :excerpt,
                            :excerptHash, :retrievalMethod, :score, 'ALLOWED', CAST(:metadata AS jsonb), :recordedAt
                        )
                        ON CONFLICT ON CONSTRAINT uq_agent_runtime_evidence_fact DO NOTHING
                        RETURNING evidence_id
                        """)
                .bind("evidenceId", insert.evidenceId())
                .bind("runId", insert.runId())
                .bind("toolCallId", insert.toolCallId())
                .bind("iteration", insert.iteration())
                .bind("sourceId", insert.sourceId())
                .bind("versionId", insert.versionId())
                .bind("chunkId", insert.chunkId())
                .bind("contentHash", insert.contentHash())
                .bind("excerpt", insert.excerpt())
                .bind("excerptHash", insert.excerptHash())
                .bind("retrievalMethod", insert.retrievalMethod().name())
                .bind("metadata", json(insert.metadata()))
                .bind("recordedAt", insert.recordedAt());
        spec = bindNullable(spec, "sessionId", insert.sessionId(), UUID.class);
        spec = bindNullable(spec, "branchId", insert.branchId(), UUID.class);
        spec = bindNullable(spec, "turnId", insert.turnId(), UUID.class);
        spec = bindNullable(spec, "score", insert.score(), Double.class);
        return spec.map((row, metadata) -> row.get("evidence_id", UUID.class))
                .one()
                .then(findFact(insert));
    }

    Mono<Void> appendStructuredClaims(UUID evidenceId, List<GroundingClaim> claims) {
        UUID persistedEvidenceId = java.util.Objects.requireNonNull(evidenceId, "evidenceId");
        List<GroundingClaim> values = List.copyOf(claims == null ? List.of() : claims);
        return Flux.fromIterable(values)
                .concatMap(claim -> appendStructuredClaim(persistedEvidenceId, claim))
                .then();
    }

    Flux<AgentRuntimeEvidenceRecord> findByRun(UUID runId) {
        return databaseClient.sql("""
                        SELECT
                        """ + EVIDENCE_COLUMNS + """
                        """ + EVIDENCE_FROM + """
                        WHERE run_id = :runId
                        ORDER BY iteration, recorded_at, evidence_id
                        """)
                .bind("runId", runId)
                .map((row, metadata) -> mapEvidence(row))
                .all();
    }

    Flux<AgentRuntimeEvidenceRecord> findByCoordinates(
            UUID runId,
            UUID sessionId,
            UUID branchId,
            UUID turnId
    ) {
        return databaseClient.sql("""
                        SELECT
                        """ + EVIDENCE_COLUMNS + """
                        """ + EVIDENCE_FROM + """
                        WHERE run_id = :runId
                          AND session_id = :sessionId
                          AND branch_id = :branchId
                          AND turn_id = :turnId
                        ORDER BY iteration, recorded_at, evidence_id
                        """)
                .bind("runId", runId)
                .bind("sessionId", sessionId)
                .bind("branchId", branchId)
                .bind("turnId", turnId)
                .map((row, metadata) -> mapEvidence(row))
                .all();
    }

    Mono<AgentRuntimeEvidenceRecord> findById(UUID evidenceId) {
        return databaseClient.sql("""
                        SELECT
                        """ + EVIDENCE_COLUMNS + """
                        """ + EVIDENCE_FROM + """
                        WHERE evidence_id = :evidenceId
                        """)
                .bind("evidenceId", evidenceId)
                .map((row, metadata) -> mapEvidence(row))
                .one();
    }

    Mono<AgentRuntimeCitation> linkCitation(UUID assistantMessageId, UUID evidenceId, int ordinal) {
        UUID citationId = idSource.next("agent-runtime-evidence-citation");
        return databaseClient.sql("""
                        INSERT INTO agent_runtime_citation_links (
                            citation_id, assistant_message_id, evidence_id, ordinal
                        ) VALUES (:citationId, :assistantMessageId, :evidenceId, :ordinal)
                        ON CONFLICT ON CONSTRAINT uq_agent_runtime_citation_message_evidence DO NOTHING
                        RETURNING citation_id
                        """)
                .bind("citationId", citationId)
                .bind("assistantMessageId", assistantMessageId)
                .bind("evidenceId", evidenceId)
                .bind("ordinal", ordinal)
                .map((row, metadata) -> row.get("citation_id", UUID.class))
                .one()
                .then(findCitation(assistantMessageId, evidenceId));
    }

    Flux<AgentRuntimeCitation> findCitations(UUID assistantMessageId) {
        return databaseClient.sql(citationSelect() + """
                        WHERE link.assistant_message_id = :assistantMessageId
                        ORDER BY link.ordinal, link.citation_id
                        """)
                .bind("assistantMessageId", assistantMessageId)
                .map((row, metadata) -> mapCitation(row))
                .all();
    }

    Flux<AgentRuntimeCitation> findCitations(List<UUID> assistantMessageIds) {
        if (assistantMessageIds == null || assistantMessageIds.isEmpty()) {
            return Flux.empty();
        }
        UUID[] messageIds = assistantMessageIds.toArray(UUID[]::new);
        return databaseClient.sql(citationSelect() + """
                        WHERE link.assistant_message_id = ANY(:assistantMessageIds)
                        ORDER BY link.assistant_message_id, link.ordinal, link.citation_id
                        """)
                .bind("assistantMessageIds", messageIds)
                .map((row, metadata) -> mapCitation(row))
                .all();
    }

    private Mono<AgentRuntimeEvidenceRecord> findFact(AgentRuntimeEvidenceInsert insert) {
        return databaseClient.sql("""
                        SELECT
                        """ + EVIDENCE_COLUMNS + """
                        """ + EVIDENCE_FROM + """
                        WHERE run_id = :runId
                          AND tool_call_id = :toolCallId
                          AND source_id = :sourceId
                          AND version_id = :versionId
                          AND chunk_id = :chunkId
                          AND excerpt_hash = :excerptHash
                        """)
                .bind("runId", insert.runId())
                .bind("toolCallId", insert.toolCallId())
                .bind("sourceId", insert.sourceId())
                .bind("versionId", insert.versionId())
                .bind("chunkId", insert.chunkId())
                .bind("excerptHash", insert.excerptHash())
                .map((row, metadata) -> mapEvidence(row))
                .one();
    }

    private Mono<AgentRuntimeCitation> findCitation(UUID assistantMessageId, UUID evidenceId) {
        return databaseClient.sql(citationSelect() + """
                        WHERE link.assistant_message_id = :assistantMessageId
                          AND link.evidence_id = :evidenceId
                        """)
                .bind("assistantMessageId", assistantMessageId)
                .bind("evidenceId", evidenceId)
                .map((row, metadata) -> mapCitation(row))
                .one();
    }

    private Mono<Void> appendStructuredClaim(UUID evidenceId, GroundingClaim claim) {
        GroundingClaim value = java.util.Objects.requireNonNull(claim, "structured claim");
        UUID claimId = idSource.next("agent-runtime-evidence-claim");
        return databaseClient.sql("""
                        INSERT INTO agent_runtime_evidence_claims (
                            claim_id, evidence_id, comparison_scope, value_type,
                            normalization_rule_version, claim_key, normalized_value,
                            claim_fingerprint, producer
                        ) VALUES (
                            :claimId, :evidenceId, :comparisonScope, :valueType,
                            :ruleVersion, :claimKey, :normalizedValue, :fingerprint,
                            'SERVER_RETRIEVAL'
                        )
                        ON CONFLICT ON CONSTRAINT uq_runtime_evidence_claim_rule DO NOTHING
                        RETURNING claim_fingerprint
                        """)
                .bind("claimId", claimId)
                .bind("evidenceId", evidenceId)
                .bind("comparisonScope", value.comparisonScope().name())
                .bind("valueType", value.valueType().name())
                .bind("ruleVersion", value.normalizationRuleVersion())
                .bind("claimKey", value.claimKey())
                .bind("normalizedValue", value.normalizedValue())
                .bind("fingerprint", value.fingerprint())
                .map((row, metadata) -> row.get("claim_fingerprint", String.class))
                .one()
                .switchIfEmpty(findClaimFingerprint(evidenceId, value))
                .flatMap(actual -> value.fingerprint().equals(actual)
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Structured claim key already exists with different content"
                        )));
    }

    private Mono<String> findClaimFingerprint(UUID evidenceId, GroundingClaim claim) {
        return databaseClient.sql("""
                        SELECT claim_fingerprint
                          FROM agent_runtime_evidence_claims
                         WHERE evidence_id = :evidenceId
                           AND comparison_scope = :comparisonScope
                           AND value_type = :valueType
                           AND normalization_rule_version = :ruleVersion
                           AND claim_key = :claimKey
                        """)
                .bind("evidenceId", evidenceId)
                .bind("comparisonScope", claim.comparisonScope().name())
                .bind("valueType", claim.valueType().name())
                .bind("ruleVersion", claim.normalizationRuleVersion())
                .bind("claimKey", claim.claimKey())
                .map((row, metadata) -> row.get("claim_fingerprint", String.class))
                .one();
    }

    private String citationSelect() {
        return """
                SELECT
                    link.citation_id,
                    link.assistant_message_id,
                    link.ordinal,
                    evidence.evidence_id,
                    evidence.source_id,
                    evidence.version_id,
                    evidence.chunk_id,
                    evidence.content_hash,
                    evidence.excerpt,
                    COALESCE(
                        NULLIF(evidence.metadata ->> 'sourceDisplayName', ''),
                        source.display_name
                    ) AS source_name,
                    evidence.score
                FROM agent_runtime_citation_links link
                JOIN agent_runtime_evidence evidence ON evidence.evidence_id = link.evidence_id
                JOIN agent_sources source ON source.source_id = evidence.source_id
                """;
    }

    private AgentRuntimeEvidenceRecord mapEvidence(Row row) {
        return new AgentRuntimeEvidenceRecord(
                row.get("evidence_id", UUID.class),
                row.get("run_id", UUID.class),
                row.get("session_id", UUID.class),
                row.get("branch_id", UUID.class),
                row.get("turn_id", UUID.class),
                row.get("tool_call_id", UUID.class),
                number(row, "iteration", Integer.class).intValue(),
                row.get("source_id", UUID.class),
                row.get("version_id", UUID.class),
                row.get("chunk_id", String.class),
                row.get("content_hash", String.class),
                row.get("excerpt", String.class),
                row.get("excerpt_hash", String.class),
                EvidenceRetrievalMethod.valueOf(row.get("retrieval_method", String.class)),
                row.get("score", Double.class),
                metadata(row.get("metadata_json", String.class)),
                instant(row.get("recorded_at", OffsetDateTime.class)),
                mapGroundingAssessment(row)
        );
    }

    private GroundingAssessment mapGroundingAssessment(Row row) {
        return new GroundingAssessment(
                new TrustAssessment(
                        Set.of(TrustBasis.valueOf(row.get("effective_trust_basis", String.class))),
                        TrustStatus.valueOf(row.get("effective_trust_status", String.class)),
                        Boolean.TRUE.equals(row.get("effective_authorized", Boolean.class)),
                        Boolean.TRUE.equals(row.get("effective_integrity_verified", Boolean.class))
                ),
                new FreshnessAssessment(
                        FreshnessStatus.valueOf(row.get("effective_freshness_status", String.class)),
                        instant(row.get("effective_freshness_as_of", OffsetDateTime.class)),
                        instant(row.get("effective_freshness_valid_until", OffsetDateTime.class))
                ),
                new ContradictionAssessment(
                        ContradictionStatus.valueOf(row.get(
                                "effective_contradiction_status",
                                String.class
                        )),
                        ContradictionReason.valueOf(row.get(
                                "effective_contradiction_reason",
                                String.class
                        ))
                ),
                1,
                instant(row.get("assessment_created_at", OffsetDateTime.class)),
                AssessmentOrigin.valueOf(row.get("assessment_origin", String.class))
        );
    }

    private AgentRuntimeCitation mapCitation(Row row) {
        return new AgentRuntimeCitation(
                row.get("citation_id", UUID.class),
                row.get("assistant_message_id", UUID.class),
                number(row, "ordinal", Integer.class).intValue(),
                row.get("evidence_id", UUID.class),
                row.get("source_id", UUID.class),
                row.get("version_id", UUID.class),
                row.get("chunk_id", String.class),
                row.get("content_hash", String.class),
                row.get("excerpt", String.class),
                row.get("source_name", String.class),
                row.get("score", Double.class)
        );
    }

    private String json(Map<String, Object> value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Evidence metadata is not valid JSON", error);
        }
    }

    private Map<String, Object> metadata(String value) {
        if (value == null || value.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(value, JSON_MAP);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Stored evidence metadata is invalid", error);
        }
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private static <T extends Number> T number(Row row, String column, Class<T> type) {
        T value = row.get(column, type);
        if (value == null) {
            throw new IllegalStateException("Required numeric evidence column is null: " + column);
        }
        return value;
    }

    private static <T> DatabaseClient.GenericExecuteSpec bindNullable(
            DatabaseClient.GenericExecuteSpec spec,
            String name,
            T value,
            Class<T> type
    ) {
        return value == null ? spec.bindNull(name, type) : spec.bind(name, value);
    }
}
