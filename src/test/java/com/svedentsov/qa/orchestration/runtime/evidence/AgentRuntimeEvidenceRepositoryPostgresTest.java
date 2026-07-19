package com.svedentsov.qa.orchestration.runtime.evidence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.grounding.ContradictionStatus;
import com.svedentsov.qa.orchestration.runtime.grounding.FreshnessStatus;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingClaim;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingComparisonScope;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingValueType;
import com.svedentsov.qa.orchestration.runtime.grounding.TrustBasis;
import com.svedentsov.qa.orchestration.runtime.grounding.TrustStatus;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.test.StepVerifier;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Testcontainers
class AgentRuntimeEvidenceRepositoryPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_evidence")
            .withUsername("qa")
            .withPassword("qa");

    private AgentRuntimeEvidenceLedgerService service;
    private DatabaseClient databaseClient;
    private R2dbcTransactionManager transactionManager;

    @BeforeAll
    static void migrate() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            execute(connection, "CREATE TABLE chat_sessions (session_id UUID PRIMARY KEY)");
            execute(connection, """
                    CREATE TABLE chat_messages (
                        id UUID PRIMARY KEY,
                        session_id UUID NOT NULL,
                        role VARCHAR(50) NOT NULL,
                        content TEXT NOT NULL,
                        parent_id UUID,
                        branch_id UUID,
                        turn_id UUID,
                        task_id UUID,
                        runtime_status VARCHAR(40),
                        CONSTRAINT uq_test_chat_message_session_id UNIQUE (session_id, id),
                        created_at TIMESTAMPTZ NOT NULL DEFAULT now()
                    )
                    """);
            applyMigration(connection, "/db/migration/V321__Create_agent_source_registry.sql");
            applyMigration(connection, "/db/migration/V325__Create_agent_runtime_evidence_ledger.sql");
            applyMigration(connection, "/db/migration/V329__Harden_agent_runtime_citation_chat_lineage.sql");
            applyMigration(connection, "/db/migration/V344__Create_atomic_agent_turn_commit_outbox.sql");
            UUID legacySession = UUID.randomUUID();
            UUID legacyTurn = UUID.randomUUID();
            UUID legacyBranch = UUID.randomUUID();
            UUID legacySource = UUID.randomUUID();
            UUID legacyVersion = UUID.randomUUID();
            UUID legacyEvidence = UUID.randomUUID();
            execute(connection, "INSERT INTO chat_sessions(session_id) VALUES ('%s')"
                    .formatted(legacySession));
            execute(connection, """
                    INSERT INTO chat_messages(id, session_id, role, content)
                    VALUES ('%s', '%s', 'USER', 'legacy question')
                    """.formatted(legacyTurn, legacySession));
            execute(connection, """
                    INSERT INTO agent_sources(
                        source_id, owner_id, access_scope, display_name, normalized_name
                    ) VALUES ('%s', 'legacy-owner', 'OWNER', 'legacy.txt', 'legacy.txt')
                    """.formatted(legacySource));
            execute(connection, """
                    INSERT INTO agent_source_versions(
                        version_id, source_id, version_number, content_hash, storage_uri,
                        mime_type, content_size_bytes, status, ready_at
                    ) VALUES (
                        '%s', '%s', 1, '%s', 'file:///legacy.txt',
                        'text/plain', 6, 'READY', now()
                    )
                    """.formatted(legacyVersion, legacySource, "d".repeat(64)));
            execute(connection, """
                    UPDATE agent_sources SET current_version_id = '%s' WHERE source_id = '%s'
                    """.formatted(legacyVersion, legacySource));
            execute(connection, """
                    INSERT INTO agent_runtime_evidence(
                        evidence_id, run_id, session_id, branch_id, turn_id, tool_call_id,
                        iteration, source_id, version_id, chunk_id, content_hash, excerpt,
                        excerpt_hash, retrieval_method, acl_decision, metadata
                    ) VALUES (
                        '%s', '%s', '%s', '%s', '%s', '%s',
                        0, '%s', '%s', 'legacy', '%s', 'legacy',
                        encode(digest(convert_to('legacy', 'UTF8'), 'sha256'), 'hex'),
                        'RAW', 'ALLOWED', '{}'::jsonb
                    )
                    """.formatted(
                    legacyEvidence,
                    UUID.randomUUID(),
                    legacySession,
                    legacyBranch,
                    legacyTurn,
                    UUID.randomUUID(),
                    legacySource,
                    legacyVersion,
                    "d".repeat(64)
            ));
            applyMigration(connection, "/db/migration/V353__Create_grounding_boundary_assessments.sql");
            try (Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("""
                         SELECT trust_status, freshness_status, contradiction_status,
                                assessment_origin
                           FROM agent_runtime_evidence_assessments
                          WHERE evidence_id = '%s'
                         """.formatted(legacyEvidence))) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString("trust_status")).isEqualTo("UNKNOWN");
                assertThat(result.getString("freshness_status")).isEqualTo("NOT_ASSESSED");
                assertThat(result.getString("contradiction_status")).isEqualTo("UNKNOWN");
                assertThat(result.getString("assessment_origin")).isEqualTo("LEGACY_BACKFILL");
            }
            try (Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("""
                         SELECT effective_trust_status, effective_freshness_status,
                                effective_contradiction_status
                           FROM agent_runtime_grounding_evidence
                          WHERE evidence_id = '%s'
                         """.formatted(legacyEvidence))) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString("effective_trust_status")).isEqualTo("UNKNOWN");
                assertThat(result.getString("effective_freshness_status"))
                        .isEqualTo("NOT_ASSESSED");
                assertThat(result.getString("effective_contradiction_status"))
                        .isEqualTo("UNKNOWN");
            }
            applyMigration(connection, "/db/migration/V429__Trust_proven_owner_source_inheritance.sql");
        }
    }

    @BeforeEach
    void setUp() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    TRUNCATE TABLE
                        agent_runtime_contradiction_receipts,
                        agent_runtime_evidence_claims,
                        agent_runtime_evidence_assessments,
                        agent_turn_commit_outbox,
                        agent_turn_commits,
                        agent_runtime_citation_links,
                        agent_runtime_evidence
                    """);
            execute(connection, "DELETE FROM agent_session_artifact_bindings");
            execute(connection, "UPDATE agent_sources SET current_version_id = NULL");
            execute(connection, "DELETE FROM agent_source_versions");
            execute(connection, "DELETE FROM agent_sources");
            execute(connection, "DELETE FROM chat_messages");
            execute(connection, "DELETE FROM chat_sessions");
        }
        PostgresqlConnectionConfiguration configuration = PostgresqlConnectionConfiguration.builder()
                .host(postgres.getHost())
                .port(postgres.getFirstMappedPort())
                .database(postgres.getDatabaseName())
                .username(postgres.getUsername())
                .password(postgres.getPassword())
                .build();
        PostgresqlConnectionFactory connectionFactory = new PostgresqlConnectionFactory(configuration);
        databaseClient = DatabaseClient.create(connectionFactory);
        transactionManager = new R2dbcTransactionManager(connectionFactory);
        AgentRuntimeEvidenceRepository repository = new AgentRuntimeEvidenceRepository(
                databaseClient,
                new ObjectMapper()
        );
        service = new AgentRuntimeEvidenceLedgerService(
                repository,
                transactionManager
        );
    }

    @Test
    void appendIsIdempotentImmutableAndCitationsSurviveReloadWithExactLineage() throws SQLException {
        Fixture fixture = fixture();
        AgentRuntimeEvidenceDraft draft = new AgentRuntimeEvidenceDraft(
                UUID.randomUUID(), fixture.sessionId(), fixture.branchId(), fixture.turnId(),
                UUID.randomUUID(), 0, "chunk-7", "The exact verified fact is 73.",
                EvidenceRetrievalMethod.SOURCE_READ, 1.0d, Map.of("retrieval", "source_read")
        );

        AgentRuntimeEvidenceRecord first = service.appendAuthorized(fixture.handle(), draft).block();
        AgentRuntimeEvidenceRecord repeated = service.appendAuthorized(fixture.handle(), draft).block();

        assertThat(first).isNotNull();
        assertThat(repeated).isNotNull();
        assertThat(repeated.evidenceId()).isEqualTo(first.evidenceId());
        assertThat(rowCount("agent_runtime_evidence")).isEqualTo(1);

        List<AgentRuntimeCitation> linked = service.linkCitations(
                fixture.assistantMessageId(), List.of(first)
        ).block();
        List<AgentRuntimeCitation> reloaded = service.citationsForMessage(
                fixture.assistantMessageId()
        ).collectList().block();

        assertThat(linked).hasSize(1);
        assertThat(reloaded).isEqualTo(linked);
        assertThat(reloaded.getFirst())
                .extracting(
                        AgentRuntimeCitation::sourceId,
                        AgentRuntimeCitation::versionId,
                        AgentRuntimeCitation::chunkId,
                        AgentRuntimeCitation::contentHash,
                        AgentRuntimeCitation::excerpt
                )
                .containsExactly(
                        fixture.handle().sourceId(),
                        fixture.handle().versionId(),
                        "chunk-7",
                        fixture.handle().contentHash(),
                        "The exact verified fact is 73."
                );

        assertThatThrownBy(() -> {
            try (Connection connection = jdbcConnection()) {
                execute(connection, """
                        UPDATE agent_runtime_evidence SET excerpt = 'forged' WHERE evidence_id = '%s'
                        """.formatted(first.evidenceId()));
            }
        })
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("append-only");
    }

    @Test
    void sameFactKeyWithDifferentSemanticPayloadIsRejectedAndOriginalStaysUnchanged()
            throws SQLException {
        Fixture fixture = fixture();
        UUID runId = UUID.randomUUID();
        UUID toolCallId = UUID.randomUUID();
        AgentRuntimeEvidenceDraft original = new AgentRuntimeEvidenceDraft(
                runId,
                fixture.sessionId(),
                fixture.branchId(),
                fixture.turnId(),
                toolCallId,
                1,
                "stable-chunk",
                "same excerpt bytes",
                EvidenceRetrievalMethod.FTS,
                0.75d,
                Map.of("query", "original")
        );
        AgentRuntimeEvidenceDraft conflicting = new AgentRuntimeEvidenceDraft(
                runId,
                fixture.sessionId(),
                fixture.branchId(),
                fixture.otherUserMessageId(),
                toolCallId,
                2,
                "stable-chunk",
                "same excerpt bytes",
                EvidenceRetrievalMethod.VECTOR,
                0.95d,
                Map.of("query", "changed")
        );

        AgentRuntimeEvidenceRecord first = service.appendAuthorized(
                fixture.handle(),
                original
        ).block();
        assertThatThrownBy(() -> service.appendAuthorized(
                fixture.handle(),
                conflicting
        ).block())
                .isInstanceOf(EvidenceIdempotencyConflictException.class)
                .hasMessage(EvidenceIdempotencyConflictException.CODE);

        List<AgentRuntimeEvidenceRecord> stored = service.evidenceForRun(runId).collectList().block();
        assertThat(stored).hasSize(1);
        assertThat(stored.getFirst())
                .extracting(
                        AgentRuntimeEvidenceRecord::evidenceId,
                        AgentRuntimeEvidenceRecord::iteration,
                        AgentRuntimeEvidenceRecord::retrievalMethod,
                        AgentRuntimeEvidenceRecord::score,
                        AgentRuntimeEvidenceRecord::metadata
                )
                .containsExactly(
                        first.evidenceId(),
                        1,
                        EvidenceRetrievalMethod.FTS,
                        0.75d,
                        Map.of("query", "original", "sourceDisplayName", "guide.txt")
                );
    }

    @Test
    void assessmentIsServerDerivedAndProviderMetadataCannotPromoteTrust() throws SQLException {
        Fixture fixture = fixture();
        AgentRuntimeCorrelationIds correlation = correlation(fixture).withNewToolCallId();
        AgentRuntimeEvidenceRecord evidence = service.appendAuthorized(
                fixture.handle(),
                AgentRuntimeEvidenceDraft.forToolCall(
                        correlation,
                        0,
                        "metadata-cannot-promote",
                        "server checked excerpt",
                        EvidenceRetrievalMethod.SOURCE_READ,
                        1.0d,
                        Map.of(
                                "trustBasis", "CONTENT_AUTHORITY",
                                "trustStatus", "TRUSTED",
                                "freshnessStatus", "CURRENT"
                        )
                )
        ).block();
        assertThat(evidence).isNotNull();
        assertThat(evidence.groundingAssessment().trust().bases())
                .containsExactly(TrustBasis.USER_BOUND);
        assertThat(evidence.groundingAssessment().trust().status())
                .isEqualTo(TrustStatus.POLICY_ALLOWED);
        assertThat(evidence.groundingAssessment().freshness().status())
                .isEqualTo(FreshnessStatus.CURRENT);
        assertThat(rowCount("agent_runtime_evidence_assessments")).isEqualTo(1);

        assertThatThrownBy(() -> {
            try (Connection connection = jdbcConnection()) {
                execute(connection, """
                        UPDATE agent_runtime_evidence_assessments
                           SET trust_basis = 'CONTENT_AUTHORITY', trust_status = 'TRUSTED'
                         WHERE evidence_id = '%s'
                        """.formatted(evidence.evidenceId()));
            }
        })
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("append-only");
    }

    @Test
    void ownerInheritedBindingRetainsUserTrustOnlyFromExactEarlierExplicitSelection() throws SQLException {
        Fixture fixture = fixture();
        UUID inheritedTurnId = insertInheritedTurn(fixture, "owner-a");

        AgentRuntimeEvidenceRecord evidence = append(
                fixture,
                correlation(fixture, inheritedTurnId).withNewToolCallId(),
                "inherited-owner",
                "evidence from the explicitly selected owner source"
        );

        assertThat(evidence.groundingAssessment().trust().bases())
                .containsExactly(TrustBasis.USER_BOUND);
        assertThat(evidence.groundingAssessment().trust().status())
                .isEqualTo(TrustStatus.POLICY_ALLOWED);
        assertThat(storedTrust(evidence.evidenceId()))
                .isEqualTo(new StoredTrust("USER_BOUND", "POLICY_ALLOWED"));
    }

    @Test
    void arbitraryOwnerSystemBindingWithoutExplicitProvenanceRemainsUnverified() throws SQLException {
        Fixture fixture = fixture();
        try (Connection connection = jdbcConnection()) {
            execute(connection, "DELETE FROM agent_session_artifact_bindings");
        }
        UUID inheritedTurnId = insertInheritedTurn(fixture, "owner-a");

        AgentRuntimeEvidenceRecord evidence = append(
                fixture,
                correlation(fixture, inheritedTurnId).withNewToolCallId(),
                "unproven-owner-system",
                "authorization alone is not trust"
        );

        assertThat(evidence.groundingAssessment().trust().bases())
                .containsExactly(TrustBasis.AUTHORIZATION_ONLY);
        assertThat(evidence.groundingAssessment().trust().status())
                .isEqualTo(TrustStatus.UNVERIFIED);
        assertThat(storedTrust(evidence.evidenceId()))
                .isEqualTo(new StoredTrust("AUTHORIZATION_ONLY", "UNVERIFIED"));
    }

    @Test
    void ownerInheritanceCannotBorrowExplicitTrustFromAnotherActor() throws SQLException {
        Fixture fixture = fixture();
        UUID inheritedTurnId = insertInheritedTurn(fixture, "different-actor");

        AgentRuntimeEvidenceRecord evidence = append(
                fixture,
                correlation(fixture, inheritedTurnId).withNewToolCallId(),
                "cross-actor-owner-system",
                "another actor cannot inherit this selection"
        );

        assertThat(evidence.groundingAssessment().trust().bases())
                .containsExactly(TrustBasis.AUTHORIZATION_ONLY);
        assertThat(evidence.groundingAssessment().trust().status())
                .isEqualTo(TrustStatus.UNVERIFIED);
        assertThat(storedTrust(evidence.evidenceId()))
                .isEqualTo(new StoredTrust("AUTHORIZATION_ONLY", "UNVERIFIED"));
    }

    @Test
    void currentVersionBecomesPinnedThenStaleWhenExactBindingIsRevoked() throws SQLException {
        Fixture fixture = fixture();
        AgentRuntimeCorrelationIds correlation = correlation(fixture).withNewToolCallId();
        AgentRuntimeEvidenceRecord evidence = service.appendAuthorized(
                fixture.handle(),
                AgentRuntimeEvidenceDraft.forToolCall(
                        correlation,
                        0,
                        "pin",
                        "accepted-turn snapshot",
                        EvidenceRetrievalMethod.SOURCE_READ,
                        1.0d,
                        Map.of()
                )
        ).block();
        assertThat(evidence.groundingAssessment().freshness().status())
                .isEqualTo(FreshnessStatus.CURRENT);
        UUID nextVersionId = UUID.randomUUID();
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    INSERT INTO agent_source_versions(
                        version_id, source_id, version_number, content_hash, storage_uri,
                        mime_type, content_size_bytes, status, ready_at
                    ) VALUES (
                        '%s', '%s', 2, '%s', 'file:///uploads/guide-v2.txt',
                        'text/plain', 40, 'READY', now()
                    )
                    """.formatted(
                    nextVersionId,
                    fixture.handle().sourceId(),
                    "c".repeat(64)
            ));
            execute(connection, """
                    UPDATE agent_sources SET current_version_id = '%s' WHERE source_id = '%s'
                    """.formatted(nextVersionId, fixture.handle().sourceId()));
        }

        AgentRuntimeEvidenceRecord pinned = service.evidenceForRun(correlation.runId())
                .single().block();
        assertThat(pinned.groundingAssessment().freshness().status())
                .isEqualTo(FreshnessStatus.PINNED_SNAPSHOT);

        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    UPDATE agent_session_artifact_bindings
                       SET active = FALSE, deactivated_at = now()
                     WHERE session_id = '%s'
                       AND branch_id = '%s'
                       AND turn_id = '%s'
                       AND source_id = '%s'
                       AND version_id = '%s'
                    """.formatted(
                    fixture.sessionId(),
                    fixture.branchId(),
                    fixture.turnId(),
                    fixture.handle().sourceId(),
                    fixture.handle().versionId()
            ));
        }

        AgentRuntimeEvidenceRecord stale = service.evidenceForRun(correlation.runId())
                .single().block();
        assertThat(stale.groundingAssessment().freshness().status())
                .isEqualTo(FreshnessStatus.STALE);
        assertThat(stale.groundingAssessment().trust().status())
                .isEqualTo(TrustStatus.UNVERIFIED);

        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    UPDATE agent_source_versions
                       SET status = 'DELETED', deleted_at = now(), updated_at = now()
                     WHERE source_id = '%s' AND version_id = '%s'
                    """.formatted(
                    fixture.handle().sourceId(),
                    fixture.handle().versionId()
            ));
        }
        AgentRuntimeEvidenceRecord expired = service.evidenceForRun(correlation.runId())
                .single().block();
        assertThat(expired.groundingAssessment().freshness().status())
                .isEqualTo(FreshnessStatus.EXPIRED);
    }

    @Test
    void structuredConflictIsScopedAndExplicitReceiptMustBeConsistent() throws SQLException {
        Fixture fixture = fixture();
        AgentRuntimeCorrelationIds base = correlation(fixture);
        GroundingClaim ready = GroundingClaim.normalize(
                GroundingComparisonScope.ACCEPTED_TURN,
                GroundingValueType.TEXT,
                "release.status",
                "ready"
        );
        GroundingClaim blocked = GroundingClaim.normalize(
                GroundingComparisonScope.ACCEPTED_TURN,
                GroundingValueType.TEXT,
                "release.status",
                "blocked"
        );
        AgentRuntimeAuthorizedEvidenceAppend first = new AgentRuntimeAuthorizedEvidenceAppend(
                fixture.handle(),
                AgentRuntimeEvidenceDraft.forToolCall(
                        base.withNewToolCallId(),
                        0,
                        "claim-ready",
                        "release is ready",
                        EvidenceRetrievalMethod.SOURCE_READ,
                        1.0d,
                        Map.of()
                ),
                List.of(ready)
        );
        AgentRuntimeAuthorizedEvidenceAppend second = new AgentRuntimeAuthorizedEvidenceAppend(
                fixture.handle(),
                AgentRuntimeEvidenceDraft.forToolCall(
                        base.withNewToolCallId(),
                        0,
                        "claim-blocked",
                        "release is blocked",
                        EvidenceRetrievalMethod.SOURCE_READ,
                        1.0d,
                        Map.of()
                ),
                List.of(blocked)
        );
        List<AgentRuntimeEvidenceRecord> conflict = service.appendAuthorizedBatch(
                List.of(first, second)
        ).block();
        assertThat(conflict).hasSize(2);
        assertThat(conflict)
                .allSatisfy(record -> assertThat(
                        record.groundingAssessment().contradiction().status()
                ).isEqualTo(ContradictionStatus.CONFLICT));

        AgentRuntimeEvidenceRecord unrelated = service.appendAuthorized(
                fixture.handle(),
                AgentRuntimeEvidenceDraft.forToolCall(
                        base.withNewToolCallId(),
                        0,
                        "unrelated-evidence",
                        "an unrelated fact without a comparable claim",
                        EvidenceRetrievalMethod.SOURCE_READ,
                        1.0d,
                        Map.of()
                )
        ).block();
        assertThat(unrelated.groundingAssessment().contradiction().status())
                .isEqualTo(ContradictionStatus.NOT_APPLICABLE);
        AgentWorkflowProperties gateProperties = new AgentWorkflowProperties();
        gateProperties.setGroundedFinalGateEnabled(true);
        AgentRuntimeState unrelatedState = new AgentRuntimeState(
                null,
                new AgentContext(
                        base.sessionId(),
                        "unrelated-conflict-trace",
                        Map.of(
                                AgentRuntimeCorrelationIds.CONTEXT_KEY,
                                base,
                                AgentRuntimeGroundedFinalGate.CONTEXT_GROUNDING_REQUIRED,
                                true
                        )
                ),
                null,
                List.of(),
                0
        );
        AgentRuntimeGroundedFinalGate.Verdict unrelatedVerdict =
                new AgentRuntimeGroundedFinalGate(gateProperties, service)
                        .evaluate(unrelatedState, List.of(unrelated.evidenceId()))
                        .block();
        assertThat(unrelatedVerdict).isNotNull();
        assertThat(unrelatedVerdict.allowsCompletion()).isTrue();

        AgentRuntimeCorrelationIds otherRun = correlation(fixture).withNewToolCallId();
        AgentRuntimeEvidenceRecord isolated = service.appendAuthorizedBatch(List.of(
                new AgentRuntimeAuthorizedEvidenceAppend(
                        fixture.handle(),
                        AgentRuntimeEvidenceDraft.forToolCall(
                                otherRun,
                                0,
                                "isolated-claim",
                                "another run is blocked",
                                EvidenceRetrievalMethod.SOURCE_READ,
                                1.0d,
                                Map.of()
                        ),
                        List.of(blocked)
                )
        )).block().getFirst();
        assertThat(isolated.groundingAssessment().contradiction().status())
                .isEqualTo(ContradictionStatus.NOT_DETECTED);

        List<UUID> claimIds = claimIdsForEvidence(List.of(
                conflict.get(0).evidenceId(),
                conflict.get(1).evidenceId()
        ));
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    INSERT INTO agent_runtime_contradiction_receipts(
                        receipt_id, left_claim_id, right_claim_id, comparison_scope,
                        value_type, normalization_rule_version, claim_key
                    ) VALUES (
                        gen_random_uuid(), least('%s'::uuid, '%s'::uuid),
                        greatest('%s'::uuid, '%s'::uuid), 'ACCEPTED_TURN',
                        'TEXT', 'grounding-v1', 'release.status'
                    )
                    """.formatted(
                    claimIds.get(0), claimIds.get(1), claimIds.get(0), claimIds.get(1)
            ));
        }
        List<AgentRuntimeEvidenceRecord> confirmed = service.evidenceForSelection(
                base,
                conflict.stream().map(AgentRuntimeEvidenceRecord::evidenceId).toList()
        ).block();
        assertThat(confirmed).allSatisfy(record -> assertThat(
                record.groundingAssessment().contradiction().status()
        ).isEqualTo(ContradictionStatus.CONFIRMED));

        UUID isolatedClaimId = claimIdsForEvidence(List.of(isolated.evidenceId())).getFirst();
        assertThatThrownBy(() -> {
            try (Connection connection = jdbcConnection()) {
                execute(connection, """
                        INSERT INTO agent_runtime_contradiction_receipts(
                            receipt_id, left_claim_id, right_claim_id, comparison_scope,
                            value_type, normalization_rule_version, claim_key
                        ) VALUES (
                            gen_random_uuid(), least('%s'::uuid, '%s'::uuid),
                            greatest('%s'::uuid, '%s'::uuid), 'ACCEPTED_TURN',
                            'TEXT', 'grounding-v1', 'release.status'
                        )
                        """.formatted(
                        claimIds.get(0), isolatedClaimId, claimIds.get(0), isolatedClaimId
                ));
            }
        }).isInstanceOf(SQLException.class);

        assertThatThrownBy(() -> {
            try (Connection connection = jdbcConnection()) {
                execute(connection, """
                        INSERT INTO agent_runtime_contradiction_receipts(
                            receipt_id, left_claim_id, right_claim_id, comparison_scope,
                            value_type, normalization_rule_version, claim_key
                        ) VALUES (
                            gen_random_uuid(), greatest('%s'::uuid, '%s'::uuid),
                            least('%s'::uuid, '%s'::uuid), 'ACCEPTED_TURN',
                            'TEXT', 'grounding-v1', 'release.status'
                        )
                        """.formatted(
                        claimIds.get(0), claimIds.get(1), claimIds.get(0), claimIds.get(1)
                ));
            }
        }).isInstanceOf(SQLException.class);

        assertThatThrownBy(() -> {
            try (Connection connection = jdbcConnection()) {
                execute(connection, """
                        UPDATE agent_runtime_evidence_claims
                           SET normalized_value = 'forged'
                         WHERE claim_id = '%s'
                        """.formatted(claimIds.getFirst()));
            }
        }).isInstanceOf(SQLException.class).hasMessageContaining("append-only");
        assertThatThrownBy(() -> {
            try (Connection connection = jdbcConnection()) {
                execute(connection, "DELETE FROM agent_runtime_contradiction_receipts");
            }
        }).isInstanceOf(SQLException.class).hasMessageContaining("append-only");
    }

    @Test
    void databaseRejectsNonCanonicalDirectClaims() throws SQLException {
        Fixture fixture = fixture();
        AgentRuntimeEvidenceRecord evidence = append(
                fixture,
                correlation(fixture).withNewToolCallId(),
                "canonical-guard",
                "claim source"
        );

        assertThatThrownBy(() -> insertRawClaim(
                evidence.evidenceId(),
                "BOOLEAN",
                "feature.enabled",
                "yes"
        )).isInstanceOf(SQLException.class);
        assertThatThrownBy(() -> insertRawClaim(
                evidence.evidenceId(),
                "NUMBER",
                "failure.rate",
                "01.0"
        )).isInstanceOf(SQLException.class);
        assertThatThrownBy(() -> insertRawClaim(
                evidence.evidenceId(),
                "TEXT",
                " bad.key ",
                "value"
        )).isInstanceOf(SQLException.class);
    }

    @Test
    void databaseRejectsForgedHashAndInvalidCitationChatLineage() throws SQLException {
        Fixture fixture = fixture();
        SourceHandle forged = new SourceHandle(
                fixture.handle().sourceId(), fixture.handle().versionId(), "guide.txt", List.of(),
                "b".repeat(64), "text/plain", 31, SourceLifecycleStatus.READY,
                null, null, fixture.handle().createdAt(), fixture.handle().readyAt()
        );
        AgentRuntimeEvidenceDraft draft = new AgentRuntimeEvidenceDraft(
                UUID.randomUUID(), fixture.sessionId(), fixture.branchId(), fixture.turnId(),
                UUID.randomUUID(), 0, "chunk", "verified", EvidenceRetrievalMethod.RAW,
                null, Map.of()
        );

        StepVerifier.create(service.appendAuthorized(forged, draft))
                .expectErrorMatches(error -> error.getMessage() != null
                        && error.getMessage().contains("content hash"))
                .verify();

        SourceHandle unknownVersion = new SourceHandle(
                fixture.handle().sourceId(), UUID.randomUUID(), "guide.txt", List.of(),
                fixture.handle().contentHash(), "text/plain", 31, SourceLifecycleStatus.READY,
                null, null, fixture.handle().createdAt(), fixture.handle().readyAt()
        );
        StepVerifier.create(service.appendAuthorized(unknownVersion, draft))
                .expectErrorMatches(error -> error.getMessage() != null
                        && error.getMessage().contains("not registered"))
                .verify();

        AgentRuntimeEvidenceDraft wrongTurn = new AgentRuntimeEvidenceDraft(
                UUID.randomUUID(), fixture.sessionId(), fixture.branchId(), UUID.randomUUID(),
                UUID.randomUUID(), 0, "chunk", "verified", EvidenceRetrievalMethod.RAW,
                null, Map.of()
        );
        StepVerifier.create(service.appendAuthorized(fixture.handle(), wrongTurn))
                .expectErrorMatches(error -> error.getMessage() != null
                        && error.getMessage().contains("accepted USER message"))
                .verify();

        AgentRuntimeEvidenceRecord evidence = service.appendAuthorized(fixture.handle(), draft).block();
        StepVerifier.create(service.linkCitations(fixture.userMessageId(), List.of(evidence)))
                .expectErrorMatches(error -> error.getMessage() != null
                        && error.getMessage().contains("assistant message"))
                .verify();
        StepVerifier.create(service.linkCitations(fixture.otherSessionAssistantId(), List.of(evidence)))
                .expectErrorMatches(error -> error.getMessage() != null
                        && error.getMessage().contains("another chat session"))
                .verify();

        AgentRuntimeEvidenceDraft anotherTurn = new AgentRuntimeEvidenceDraft(
                UUID.randomUUID(), fixture.sessionId(), fixture.branchId(), fixture.otherUserMessageId(),
                UUID.randomUUID(), 0, "other-turn", "same session but another accepted turn",
                EvidenceRetrievalMethod.RAW, null, Map.of()
        );
        AgentRuntimeEvidenceRecord anotherTurnEvidence = service.appendAuthorized(
                fixture.handle(), anotherTurn
        ).block();
        StepVerifier.create(service.linkCitations(
                        fixture.assistantMessageId(), List.of(anotherTurnEvidence)
                ))
                .expectErrorMatches(error -> error.getMessage() != null
                        && error.getMessage().contains("another accepted chat turn"))
                .verify();

        AgentRuntimeEvidenceDraft noChatCoordinates = new AgentRuntimeEvidenceDraft(
                UUID.randomUUID(), null, null, null, UUID.randomUUID(), 0,
                "scheduled", "non-chat evidence", EvidenceRetrievalMethod.RAW, null, Map.of()
        );
        AgentRuntimeEvidenceRecord nonChatEvidence = service.appendAuthorized(
                fixture.handle(), noChatCoordinates
        ).block();
        StepVerifier.create(service.linkCitations(
                        fixture.assistantMessageId(), List.of(nonChatEvidence)
                ))
                .expectErrorMatches(error -> error.getMessage() != null
                        && error.getMessage().contains("complete chat coordinates"))
                .verify();
    }

    @Test
    void multiCitationSecondFailureRollsBackWholeBatchAndGateRemainsBlocked() throws SQLException {
        Fixture fixture = fixture();
        AgentRuntimeCorrelationIds correlation = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(fixture.sessionId()),
                        new AgentRuntimeCorrelationIds.BranchId(fixture.branchId()),
                        new AgentRuntimeCorrelationIds.TurnId(fixture.turnId())
                ),
                new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                null,
                null
        ).withNewToolCallId();
        AgentRuntimeEvidenceDraft valid = AgentRuntimeEvidenceDraft.forToolCall(
                correlation,
                0,
                "chunk-1",
                "first valid citation",
                EvidenceRetrievalMethod.FTS,
                0.9d,
                Map.of()
        );
        AgentRuntimeEvidenceDraft invalidSecond = new AgentRuntimeEvidenceDraft(
                correlation.runId(),
                correlation.sessionId(),
                correlation.branchId(),
                UUID.randomUUID(),
                correlation.toolCallId(),
                0,
                "chunk-2",
                "second citation has a non-accepted turn",
                EvidenceRetrievalMethod.FTS,
                0.8d,
                Map.of()
        );

        StepVerifier.create(service.appendAuthorizedBatch(List.of(
                        new AgentRuntimeAuthorizedEvidenceAppend(fixture.handle(), valid),
                        new AgentRuntimeAuthorizedEvidenceAppend(fixture.handle(), invalidSecond)
                )))
                .expectErrorMatches(error -> error.getMessage() != null
                        && error.getMessage().contains("accepted USER message"))
                .verify();

        assertThat(rowCount("agent_runtime_evidence")).isZero();

        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setGroundedFinalGateEnabled(true);
        AgentRuntimeGroundedFinalGate gate = new AgentRuntimeGroundedFinalGate(properties, service);
        AgentRuntimeState state = new AgentRuntimeState(
                null,
                new AgentContext(
                        correlation.sessionId(),
                        "trace",
                        Map.of(
                                AgentRuntimeCorrelationIds.CONTEXT_KEY,
                                correlation.withoutToolCallId(),
                                AgentRuntimeGroundedFinalGate.CONTEXT_GROUNDING_REQUIRED,
                                true
                        )
                ),
                null,
                List.of(),
                0
        );
        StepVerifier.create(gate.evaluate(state))
                .assertNext(verdict -> {
                    assertThat(verdict.allowsCompletion()).isFalse();
                    assertThat(verdict.reasonCode()).isEqualTo("NO_USED_EVIDENCE_IDS");
                })
                .verifyComplete();
    }

    @Test
    void assistantAndOnlySelectedEvidenceLinksCommitAtomicallyInManifestOrder() throws SQLException {
        Fixture fixture = fixture();
        AgentRuntimeCorrelationIds correlation = correlation(fixture);
        AgentRuntimeEvidenceRecord first = append(
                fixture,
                correlation.withNewToolCallId(),
                "selected-1",
                "first selected fact"
        );
        AgentRuntimeEvidenceRecord decoy = append(
                fixture,
                correlation.withNewToolCallId(),
                "decoy",
                "unused decoy fact"
        );
        AgentRuntimeEvidenceRecord second = append(
                fixture,
                correlation.withNewToolCallId(),
                "selected-2",
                "second selected fact"
        );
        UUID assistantId = UUID.randomUUID();

        AgentRuntimeSavedAssistant saved = persistenceService().save(
                assistant(assistantId, correlation),
                correlation,
                List.of(second.evidenceId(), first.evidenceId())
        ).block();

        assertThat(saved).isNotNull();
        assertThat(saved.assistantMessageId()).isEqualTo(assistantId);
        assertThat(saved.citations())
                .extracting(AgentRuntimeCitation::evidenceId)
                .containsExactly(second.evidenceId(), first.evidenceId())
                .doesNotContain(decoy.evidenceId());
        assertThat(saved.sourceCitations())
                .extracting(citation -> citation.metadata().get("evidenceId"))
                .containsExactly(second.evidenceId().toString(), first.evidenceId().toString());
        List<AgentRuntimeCitation> reloaded = service.citationsForMessage(assistantId)
                .collectList()
                .block();
        assertThat(reloaded).isEqualTo(saved.citations());
        assertThat(AgentRuntimeCitationProjector.project(reloaded))
                .isEqualTo(saved.sourceCitations());
        assertThat(service.citationsForMessages(List.of(
                        fixture.assistantMessageId(),
                        assistantId
                )).collectList().block())
                .isEqualTo(saved.citations());
    }

    @Test
    void secondCitationDatabaseFailureRollsBackAssistantAndFirstLink() throws SQLException {
        Fixture fixture = fixture();
        AgentRuntimeCorrelationIds correlation = correlation(fixture);
        AgentRuntimeEvidenceRecord first = append(
                fixture,
                correlation.withNewToolCallId(),
                "rollback-1",
                "first link must roll back"
        );
        AgentRuntimeEvidenceRecord second = append(
                fixture,
                correlation.withNewToolCallId(),
                "rollback-2",
                "second link triggers failure"
        );
        UUID assistantId = UUID.randomUUID();
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    CREATE OR REPLACE FUNCTION test_fail_second_runtime_citation()
                    RETURNS trigger LANGUAGE plpgsql AS $$
                    BEGIN
                        IF NEW.ordinal = 1 THEN
                            RAISE EXCEPTION 'test second citation failure' USING ERRCODE = '23514';
                        END IF;
                        RETURN NEW;
                    END $$
                    """);
            execute(connection, """
                    CREATE TRIGGER trg_test_fail_second_runtime_citation
                    BEFORE INSERT ON agent_runtime_citation_links
                    FOR EACH ROW EXECUTE FUNCTION test_fail_second_runtime_citation()
                    """);
        }
        try {
            StepVerifier.create(persistenceService().save(
                            assistant(assistantId, correlation),
                            correlation,
                            List.of(first.evidenceId(), second.evidenceId())
                    ))
                    .expectErrorMatches(error -> error.getMessage() != null
                            && error.getMessage().contains("test second citation failure"))
                    .verify();
        } finally {
            try (Connection connection = jdbcConnection()) {
                execute(connection, "DROP TRIGGER IF EXISTS trg_test_fail_second_runtime_citation ON agent_runtime_citation_links");
                execute(connection, "DROP FUNCTION IF EXISTS test_fail_second_runtime_citation()");
            }
        }

        assertThat(messageExists(assistantId)).isFalse();
        assertThat(citationCount(assistantId)).isZero();
        assertThat(rowCount("agent_runtime_evidence")).isEqualTo(2);
    }

    @Test
    void turnCommitOutboxFailureRollsBackAssistantEvidenceAndOutcome() throws SQLException {
        Fixture fixture = fixture();
        AgentRuntimeCorrelationIds correlation = correlation(fixture);
        AgentRuntimeEvidenceRecord evidence = append(
                fixture, correlation.withNewToolCallId(), "outbox-rollback", "must all roll back");
        UUID assistantId = UUID.randomUUID();
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    CREATE OR REPLACE FUNCTION test_fail_turn_commit_outbox()
                    RETURNS trigger LANGUAGE plpgsql AS $$
                    BEGIN
                        RAISE EXCEPTION 'test outbox failure' USING ERRCODE = '23514';
                    END $$
                    """);
            execute(connection, """
                    CREATE TRIGGER trg_test_fail_turn_commit_outbox
                    BEFORE INSERT ON agent_turn_commit_outbox
                    FOR EACH ROW EXECUTE FUNCTION test_fail_turn_commit_outbox()
                    """);
        }
        try {
            StepVerifier.create(persistenceService().save(
                            assistant(assistantId, correlation), correlation, List.of(evidence.evidenceId())))
                    .expectError()
                    .verify();
        } finally {
            try (Connection connection = jdbcConnection()) {
                execute(connection, "DROP TRIGGER IF EXISTS trg_test_fail_turn_commit_outbox ON agent_turn_commit_outbox");
                execute(connection, "DROP FUNCTION IF EXISTS test_fail_turn_commit_outbox()");
            }
        }
        try (Connection connection = jdbcConnection(); Statement statement = connection.createStatement()) {
            assertThat(count(statement, "SELECT count(*) FROM chat_messages WHERE id = '" + assistantId + "'"))
                    .isZero();
            assertThat(count(statement, "SELECT count(*) FROM agent_runtime_citation_links WHERE assistant_message_id = '" + assistantId + "'"))
                    .isZero();
            assertThat(count(statement, "SELECT count(*) FROM agent_turn_commits WHERE assistant_message_id = '" + assistantId + "'"))
                    .isZero();
            assertThat(count(statement, "SELECT count(*) FROM agent_turn_commit_outbox WHERE turn_id = '" + fixture.turnId() + "'"))
                    .isZero();
        }
    }

    @Test
    void sameUserTurnCanCommitIndependentAssistantOutcomesOnTwoBranches() throws SQLException {
        Fixture fixture = fixture();
        AgentRuntimeCorrelationIds first = correlation(fixture);
        AgentRuntimeCorrelationIds second = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(fixture.sessionId()),
                        new AgentRuntimeCorrelationIds.BranchId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.TurnId(fixture.turnId())
                ),
                new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                null,
                null
        );

        StepVerifier.create(persistenceService().save(
                        assistant(UUID.randomUUID(), first), first, List.of()
                ))
                .expectNextCount(1)
                .verifyComplete();
        StepVerifier.create(persistenceService().save(
                        assistant(UUID.randomUUID(), second), second, List.of()
                ))
                .expectNextCount(1)
                .verifyComplete();

        assertThat(rowCount("agent_turn_commits")).isEqualTo(2);
        assertThat(rowCount("agent_turn_commit_outbox")).isEqualTo(2);
    }

    @Test
    void wrongTurnEvidenceManifestIsRejectedBeforeAssistantInsert() throws SQLException {
        Fixture fixture = fixture();
        AgentRuntimeCorrelationIds answerCorrelation = correlation(fixture);
        AgentRuntimeCorrelationIds foreignTurnCorrelation = correlation(
                fixture,
                fixture.otherUserMessageId()
        );
        AgentRuntimeEvidenceRecord foreignTurnEvidence = append(
                fixture,
                foreignTurnCorrelation.withNewToolCallId(),
                "foreign-turn",
                "valid evidence for a different accepted turn"
        );
        UUID assistantId = UUID.randomUUID();

        StepVerifier.create(persistenceService().save(
                        assistant(assistantId, answerCorrelation),
                        answerCorrelation,
                        List.of(foreignTurnEvidence.evidenceId())
                ))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("wrong runtime coordinates"))
                .verify();

        assertThat(messageExists(assistantId)).isFalse();
        assertThat(citationCount(assistantId)).isZero();
    }

    private Fixture fixture() throws SQLException {
        UUID sessionId = UUID.randomUUID();
        UUID otherSessionId = UUID.randomUUID();
        UUID userMessageId = UUID.randomUUID();
        UUID otherUserMessageId = UUID.randomUUID();
        UUID assistantMessageId = UUID.randomUUID();
        UUID otherAssistantId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        Instant created = Instant.now().minusSeconds(1);
        try (Connection connection = jdbcConnection()) {
            execute(connection, "INSERT INTO chat_sessions VALUES ('%s'), ('%s')"
                    .formatted(sessionId, otherSessionId));
            execute(connection, """
                    INSERT INTO chat_messages(id, session_id, role, content, parent_id) VALUES
                    ('%s', '%s', 'USER', 'question', NULL),
                    ('%s', '%s', 'USER', 'other question', NULL),
                    ('%s', '%s', 'ASSISTANT', 'answer', '%s'),
                    ('%s', '%s', 'ASSISTANT', 'other', NULL)
                    """.formatted(
                    userMessageId, sessionId,
                    otherUserMessageId, sessionId,
                    assistantMessageId, sessionId, userMessageId,
                    otherAssistantId, otherSessionId
            ));
            execute(connection, """
                    INSERT INTO agent_sources(
                        source_id, owner_id, access_scope, display_name, normalized_name
                    ) VALUES ('%s', 'owner-a', 'OWNER', 'guide.txt', 'guide.txt')
                    """.formatted(sourceId));
            execute(connection, """
                    INSERT INTO agent_source_versions(
                        version_id, source_id, version_number, content_hash, storage_uri,
                        mime_type, content_size_bytes, status, ready_at
                    ) VALUES (
                        '%s', '%s', 1, '%s', 'file:///uploads/guide.txt',
                        'text/plain', 31, 'READY', now()
                    )
                    """.formatted(versionId, sourceId, "a".repeat(64)));
            execute(connection, """
                    UPDATE agent_sources SET current_version_id = '%s' WHERE source_id = '%s'
                    """.formatted(versionId, sourceId));
            execute(connection, """
                    INSERT INTO agent_session_artifact_bindings(
                        binding_id, session_id, branch_id, turn_id, source_id, version_id,
                        owner_id, access_scope, binding_type, alias_at_bind_time,
                        bound_by, bound_by_actor_id, active
                    ) VALUES (
                        '%s', '%s', '%s', '%s', '%s', '%s',
                        'owner-a', 'OWNER', 'EXPLICIT', 'guide.txt',
                        'USER', 'owner-a', TRUE
                    )
                    """.formatted(
                    UUID.randomUUID(), sessionId, branchId, userMessageId, sourceId, versionId
            ));
        }
        SourceHandle handle = new SourceHandle(
                sourceId, versionId, "guide.txt", List.of(), "a".repeat(64),
                "text/plain", 31, SourceLifecycleStatus.READY, null, null,
                created, created.plusMillis(1)
        );
        return new Fixture(
                sessionId, userMessageId, otherUserMessageId, assistantMessageId, otherAssistantId,
                branchId, userMessageId, handle
        );
    }

    private AgentRuntimeAssistantPersistenceService persistenceService() {
        ChatMessageRepository messages = mock(ChatMessageRepository.class);
        when(messages.save(any(ChatMessage.class))).thenAnswer(invocation -> {
            ChatMessage message = invocation.getArgument(0);
            UUID id = message.getId() == null ? UUID.randomUUID() : message.getId();
            message.setId(id);
            return databaseClient.sql("""
                            INSERT INTO chat_messages(
                                id, session_id, role, content, parent_id, branch_id, turn_id, task_id, runtime_status
                            ) VALUES (
                                :id, :sessionId, :role, :content, :parentId, :branchId, :turnId, :taskId, :runtimeStatus
                            )
                            RETURNING created_at
                            """)
                    .bind("id", id)
                    .bind("sessionId", message.getSessionId())
                    .bind("role", message.getRole().name())
                    .bind("content", message.getContent())
                    .bind("parentId", message.getParentId())
                    .bind("branchId", message.getBranchId())
                    .bind("turnId", message.getTurnId())
                    .bind("taskId", message.getTaskId())
                    .bind("runtimeStatus", message.getRuntimeStatus() == null ? "INCOMPLETE" : message.getRuntimeStatus().name())
                    .map((row, metadata) -> {
                        message.setCreatedAt(row.get("created_at", OffsetDateTime.class));
                        return message;
                    })
                    .one();
        });
        return new AgentRuntimeAssistantPersistenceService(
                messages,
                service,
                new AgentRuntimeTurnCommitRepository(
                        databaseClient,
                        namespace -> UUID.randomUUID()),
                transactionManager
        );
    }

    private AgentRuntimeEvidenceRecord append(
            Fixture fixture,
            AgentRuntimeCorrelationIds toolCorrelation,
            String chunkId,
            String excerpt
    ) {
        return service.appendAuthorized(
                fixture.handle(),
                AgentRuntimeEvidenceDraft.forToolCall(
                        toolCorrelation,
                        0,
                        chunkId,
                        excerpt,
                        EvidenceRetrievalMethod.FTS,
                        0.9d,
                        Map.of()
                )
        ).block();
    }

    private UUID insertInheritedTurn(Fixture fixture, String actorId) throws SQLException {
        UUID turnId = UUID.randomUUID();
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    INSERT INTO chat_messages(
                        id, session_id, role, content, branch_id, turn_id, created_at
                    ) VALUES (
                        '%s', '%s', 'USER', 'attachment-free follow-up', '%s', '%s',
                        clock_timestamp() + interval '1 second'
                    )
                    """.formatted(
                    turnId,
                    fixture.sessionId(),
                    fixture.branchId(),
                    turnId
            ));
            execute(connection, """
                    INSERT INTO agent_session_artifact_bindings(
                        binding_id, session_id, branch_id, turn_id, source_id, version_id,
                        owner_id, access_scope, binding_type, alias_at_bind_time,
                        bound_by, bound_by_actor_id, active, created_at
                    ) VALUES (
                        '%s', '%s', '%s', '%s', '%s', '%s',
                        'owner-a', 'OWNER', 'INHERITED', 'guide.txt',
                        'SYSTEM', '%s', TRUE, clock_timestamp() + interval '2 seconds'
                    )
                    """.formatted(
                    UUID.randomUUID(),
                    fixture.sessionId(),
                    fixture.branchId(),
                    turnId,
                    fixture.handle().sourceId(),
                    fixture.handle().versionId(),
                    actorId
            ));
        }
        return turnId;
    }

    private StoredTrust storedTrust(UUID evidenceId) throws SQLException {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT trust_basis, trust_status
                       FROM agent_runtime_evidence_assessments
                      WHERE evidence_id = '%s'
                     """.formatted(evidenceId))) {
            assertThat(result.next()).isTrue();
            return new StoredTrust(
                    result.getString("trust_basis"),
                    result.getString("trust_status")
            );
        }
    }

    private AgentRuntimeCorrelationIds correlation(Fixture fixture) {
        return correlation(fixture, fixture.turnId());
    }

    private AgentRuntimeCorrelationIds correlation(Fixture fixture, UUID turnId) {
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(fixture.sessionId()),
                        new AgentRuntimeCorrelationIds.BranchId(fixture.branchId()),
                        new AgentRuntimeCorrelationIds.TurnId(turnId)
                ),
                new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                null,
                null
        );
    }

    private ChatMessage assistant(UUID id, AgentRuntimeCorrelationIds correlation) {
        return ChatMessage.builder()
                .id(id)
                .sessionId(correlation.sessionId())
                .parentId(correlation.turnId())
                .branchId(correlation.branchId())
                .turnId(correlation.turnId())
                .taskId(correlation.taskId())
                .role(MessageRole.ASSISTANT)
                .content("grounded answer")
                .build();
    }

    private int rowCount(String table) throws SQLException {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT count(*) FROM " + table)) {
            assertThat(result.next()).isTrue();
            return result.getInt(1);
        }
    }

    private boolean messageExists(UUID messageId) throws SQLException {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT EXISTS(SELECT 1 FROM chat_messages WHERE id = '" + messageId + "')"
             )) {
            assertThat(result.next()).isTrue();
            return result.getBoolean(1);
        }
    }

    private int citationCount(UUID assistantMessageId) throws SQLException {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT count(*) FROM agent_runtime_citation_links WHERE assistant_message_id = '"
                             + assistantMessageId + "'"
             )) {
            assertThat(result.next()).isTrue();
            return result.getInt(1);
        }
    }

    private static int count(Statement statement, String sql) throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getInt(1);
        }
    }

    private static List<UUID> claimIdsForEvidence(List<UUID> evidenceIds) throws SQLException {
        String ids = String.join(", ", evidenceIds.stream()
                .map(id -> "'" + id + "'")
                .toList());
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT claim_id
                       FROM agent_runtime_evidence_claims
                      WHERE evidence_id IN (%s)
                      ORDER BY claim_id
                     """.formatted(ids))) {
            List<UUID> claims = new ArrayList<>();
            while (result.next()) {
                claims.add(result.getObject(1, UUID.class));
            }
            return List.copyOf(claims);
        }
    }

    private static void insertRawClaim(
            UUID evidenceId,
            String valueType,
            String claimKey,
            String normalizedValue
    ) throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    INSERT INTO agent_runtime_evidence_claims(
                        claim_id, evidence_id, comparison_scope, value_type,
                        normalization_rule_version, claim_key, normalized_value,
                        claim_fingerprint, producer
                    ) VALUES (
                        gen_random_uuid(), '%s', 'ACCEPTED_TURN', '%s',
                        'grounding-v1', '%s', '%s',
                        encode(digest(convert_to(
                            'ACCEPTED_TURN' || chr(31) || '%s' || chr(31)
                            || 'grounding-v1' || chr(31) || '%s' || chr(31) || '%s',
                            'UTF8'
                        ), 'sha256'), 'hex'),
                        'SERVER_RETRIEVAL'
                    )
                    """.formatted(
                    evidenceId,
                    valueType,
                    claimKey,
                    normalizedValue,
                    valueType,
                    claimKey,
                    normalizedValue
            ));
        }
    }

    private static Connection jdbcConnection() throws SQLException {
        return DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()
        );
    }

    private static void applyMigration(Connection connection, String resource) throws SQLException {
        for (String statement : splitStatements(resource(resource))) {
            execute(connection, statement);
        }
    }

    private static void execute(Connection connection, String statementText) throws SQLException {
        String sql = statementText == null ? "" : statementText.trim();
        if (sql.isBlank()) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static List<String> splitStatements(String sql) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean dollarQuoted = false;
        boolean singleQuoted = false;
        boolean lineComment = false;
        for (int index = 0; index < sql.length(); index++) {
            char currentChar = sql.charAt(index);
            if (lineComment) {
                current.append(currentChar);
                if (currentChar == '\n' || currentChar == '\r') {
                    lineComment = false;
                }
                continue;
            }
            if (!dollarQuoted && !singleQuoted && currentChar == '-'
                    && index + 1 < sql.length() && sql.charAt(index + 1) == '-') {
                lineComment = true;
                current.append("--");
                index++;
                continue;
            }
            if (!singleQuoted && index + 1 < sql.length()
                    && currentChar == '$' && sql.charAt(index + 1) == '$') {
                dollarQuoted = !dollarQuoted;
                current.append("$$");
                index++;
                continue;
            }
            if (!dollarQuoted && currentChar == '\'') {
                current.append(currentChar);
                if (singleQuoted && index + 1 < sql.length() && sql.charAt(index + 1) == '\'') {
                    current.append('\'');
                    index++;
                    continue;
                }
                singleQuoted = !singleQuoted;
                continue;
            }
            if (currentChar == ';' && !dollarQuoted && !singleQuoted) {
                statements.add(current.toString());
                current.setLength(0);
                continue;
            }
            current.append(currentChar);
        }
        if (!current.isEmpty()) {
            statements.add(current.toString());
        }
        return statements;
    }

    private static String resource(String path) {
        try (InputStream stream = AgentRuntimeEvidenceRepositoryPostgresTest.class.getResourceAsStream(path)) {
            assertThat(stream).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read migration " + path, error);
        }
    }

    private record Fixture(
            UUID sessionId,
            UUID userMessageId,
            UUID otherUserMessageId,
            UUID assistantMessageId,
            UUID otherSessionAssistantId,
            UUID branchId,
            UUID turnId,
            SourceHandle handle
    ) {
    }

    private record StoredTrust(String basis, String status) {
    }
}
