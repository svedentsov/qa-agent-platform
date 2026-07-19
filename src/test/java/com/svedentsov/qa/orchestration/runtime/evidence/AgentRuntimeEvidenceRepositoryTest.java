package com.svedentsov.qa.orchestration.runtime.evidence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingClaim;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingComparisonScope;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingValueType;
import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.RowsFetchSpec;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentRuntimeEvidenceRepositoryTest {

    @Test
    void appendsEvidenceWithNullableCoordinatesAndReadsThePersistedAssessment() {
        Fixture fixture = new Fixture();
        AgentRuntimeEvidenceInsert insert = fixture.insert(null, null, null, null);

        StepVerifier.create(fixture.repository.append(insert))
                .assertNext(record -> {
                    assertThat(record.evidenceId()).isEqualTo(fixture.evidenceId);
                    assertThat(record.runId()).isEqualTo(fixture.runId);
                    assertThat(record.iteration()).isEqualTo(2);
                    assertThat(record.metadata()).containsEntry("sourceDisplayName", "Knowledge base");
                    assertThat(record.groundingAssessment().trust().acceptableForGroundedCompletion()).isTrue();
                    assertThat(record.groundingAssessment().freshness().asOf())
                            .isEqualTo(Instant.parse("2026-07-12T10:00:00Z"));
                    assertThat(record.groundingAssessment().contradiction().blocksGroundedCompletion()).isFalse();
                })
                .verifyComplete();

        verify(fixture.evidenceInsert).bindNull("sessionId", UUID.class);
        verify(fixture.evidenceInsert).bindNull("branchId", UUID.class);
        verify(fixture.evidenceInsert).bindNull("turnId", UUID.class);
        verify(fixture.evidenceInsert).bindNull("score", Double.class);

        StepVerifier.create(fixture.repository.findByRun(fixture.runId))
                .assertNext(record -> assertThat(record.excerpt()).isEqualTo("A verified source excerpt"))
                .verifyComplete();
        StepVerifier.create(fixture.repository.findByCoordinates(
                        fixture.runId, fixture.sessionId, fixture.branchId, fixture.turnId))
                .expectNextCount(1)
                .verifyComplete();
        StepVerifier.create(fixture.repository.findById(fixture.evidenceId))
                .assertNext(record -> assertThat(record.retrievalMethod()).isEqualTo(EvidenceRetrievalMethod.VECTOR))
                .verifyComplete();
    }

    @Test
    void linksCitationsAndSkipsAnEmptyCitationBatchWithoutQueryingTheDatabase() {
        Fixture fixture = new Fixture();

        StepVerifier.create(fixture.repository.linkCitation(fixture.messageId, fixture.evidenceId, 0))
                .assertNext(citation -> {
                    assertThat(citation.citationId()).isEqualTo(fixture.citationId);
                    assertThat(citation.assistantMessageId()).isEqualTo(fixture.messageId);
                    assertThat(citation.sourceName()).isEqualTo("Knowledge base");
                })
                .verifyComplete();
        verify(fixture.citationInsert).bind("citationId", fixture.citationId);

        StepVerifier.create(fixture.repository.findCitations(fixture.messageId))
                .assertNext(citation -> assertThat(citation.ordinal()).isZero())
                .verifyComplete();
        StepVerifier.create(fixture.repository.findCitations(List.of(fixture.messageId, UUID.randomUUID())))
                .expectNextCount(1)
                .verifyComplete();

        Fixture emptyBatchFixture = new Fixture();
        clearInvocations(emptyBatchFixture.databaseClient);
        StepVerifier.create(emptyBatchFixture.repository.findCitations(List.of()))
                .verifyComplete();
        verifyNoInteractions(emptyBatchFixture.databaseClient);
    }

    @Test
    void reusesTheExistingStructuredClaimOnlyWhenItsFingerprintMatches() {
        Fixture fixture = new Fixture();
        GroundingClaim claim = GroundingClaim.normalize(
                GroundingComparisonScope.RUN,
                GroundingValueType.TEXT,
                "release result",
                "Passed"
        );
        fixture.claimInsertReturnsValue = false;
        fixture.existingClaimFingerprint = claim.fingerprint();

        StepVerifier.create(fixture.repository.appendStructuredClaims(fixture.evidenceId, List.of(claim)))
                .verifyComplete();

        fixture.existingClaimFingerprint = "b".repeat(64);
        StepVerifier.create(fixture.repository.appendStructuredClaims(fixture.evidenceId, List.of(claim)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("different content"))
                .verify();
    }

    @Test
    void rejectsCorruptedPersistedMetadataBeforeItCanBeReturnedToTheRuntime() {
        Fixture fixture = new Fixture();
        fixture.evidenceRows.set(0, fixture.evidenceRow("not-valid-json"));

        assertThatThrownBy(() -> fixture.repository.findById(fixture.evidenceId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("metadata is invalid");
    }

    private static final class Fixture {

        private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        private final DatabaseClient databaseClient = mock(DatabaseClient.class);
        private final DatabaseClient.GenericExecuteSpec evidenceInsert = mock(DatabaseClient.GenericExecuteSpec.class, RETURNS_SELF);
        private final DatabaseClient.GenericExecuteSpec evidenceQuery = mock(DatabaseClient.GenericExecuteSpec.class, RETURNS_SELF);
        private final DatabaseClient.GenericExecuteSpec citationInsert = mock(DatabaseClient.GenericExecuteSpec.class, RETURNS_SELF);
        private final DatabaseClient.GenericExecuteSpec citationQuery = mock(DatabaseClient.GenericExecuteSpec.class, RETURNS_SELF);
        private final DatabaseClient.GenericExecuteSpec claimInsert = mock(DatabaseClient.GenericExecuteSpec.class, RETURNS_SELF);
        private final DatabaseClient.GenericExecuteSpec claimQuery = mock(DatabaseClient.GenericExecuteSpec.class, RETURNS_SELF);
        private final UUID evidenceId = UUID.fromString("00000000-0000-0000-0000-000000000601");
        private final UUID citationId = UUID.fromString("00000000-0000-0000-0000-000000000602");
        private final UUID claimId = UUID.fromString("00000000-0000-0000-0000-000000000603");
        private final UUID runId = UUID.fromString("00000000-0000-0000-0000-000000000604");
        private final UUID sessionId = UUID.fromString("00000000-0000-0000-0000-000000000605");
        private final UUID branchId = UUID.fromString("00000000-0000-0000-0000-000000000606");
        private final UUID turnId = UUID.fromString("00000000-0000-0000-0000-000000000607");
        private final UUID toolCallId = UUID.fromString("00000000-0000-0000-0000-000000000608");
        private final UUID sourceId = UUID.fromString("00000000-0000-0000-0000-000000000609");
        private final UUID versionId = UUID.fromString("00000000-0000-0000-0000-000000000610");
        private final UUID messageId = UUID.fromString("00000000-0000-0000-0000-000000000611");
        private final List<Map<String, Object>> evidenceRows = new ArrayList<>();
        private final List<Map<String, Object>> citationRows = new ArrayList<>();
        private boolean claimInsertReturnsValue = true;
        private String existingClaimFingerprint = "a".repeat(64);
        private final AgentRuntimeEvidenceRepository repository;

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Fixture() {
            evidenceRows.add(evidenceRow(json(Map.of("sourceDisplayName", "Knowledge base", "rank", 1))));
            citationRows.add(citationRow());
            OrchestrationIdSource ids = namespace -> namespace.contains("citation") ? citationId : claimId;
            when(databaseClient.sql(anyString())).thenAnswer(this::sql);
            when(evidenceInsert.map(any(BiFunction.class))).thenAnswer(invocation -> one(
                    invocation, Map.of("evidence_id", evidenceId)
            ));
            when(evidenceQuery.map(any(BiFunction.class))).thenAnswer(invocation -> rows(invocation, evidenceRows));
            when(citationInsert.map(any(BiFunction.class))).thenAnswer(invocation -> one(
                    invocation, Map.of("citation_id", citationId)
            ));
            when(citationQuery.map(any(BiFunction.class))).thenAnswer(invocation -> rows(invocation, citationRows));
            when(claimInsert.map(any(BiFunction.class))).thenAnswer(this::claimInsert);
            when(claimQuery.map(any(BiFunction.class))).thenAnswer(invocation -> one(
                    invocation, Map.of("claim_fingerprint", existingClaimFingerprint)
            ));
            repository = new AgentRuntimeEvidenceRepository(databaseClient, mapper, ids);
        }

        private AgentRuntimeEvidenceInsert insert(
                UUID session,
                UUID branch,
                UUID turn,
                Double score
        ) {
            return new AgentRuntimeEvidenceInsert(
                    evidenceId, runId, session, branch, turn, toolCallId, 2,
                    sourceId, versionId, "chunk-1", "c".repeat(64), "A verified source excerpt",
                    "e".repeat(64), EvidenceRetrievalMethod.VECTOR, score,
                    Map.of("sourceDisplayName", "Knowledge base", "rank", 1),
                    Instant.parse("2026-07-12T10:00:00Z")
            );
        }

        private Map<String, Object> evidenceRow(String metadataJson) {
            OffsetDateTime assessed = OffsetDateTime.ofInstant(Instant.parse("2026-07-12T10:00:00Z"), ZoneOffset.UTC);
            return Map.ofEntries(
                    Map.entry("evidence_id", evidenceId),
                    Map.entry("run_id", runId),
                    Map.entry("session_id", sessionId),
                    Map.entry("branch_id", branchId),
                    Map.entry("turn_id", turnId),
                    Map.entry("tool_call_id", toolCallId),
                    Map.entry("iteration", 2),
                    Map.entry("source_id", sourceId),
                    Map.entry("version_id", versionId),
                    Map.entry("chunk_id", "chunk-1"),
                    Map.entry("content_hash", "c".repeat(64)),
                    Map.entry("excerpt", "A verified source excerpt"),
                    Map.entry("excerpt_hash", "e".repeat(64)),
                    Map.entry("retrieval_method", "VECTOR"),
                    Map.entry("score", 0.87d),
                    Map.entry("metadata_json", metadataJson),
                    Map.entry("recorded_at", assessed),
                    Map.entry("effective_trust_basis", "CONTENT_AUTHORITY"),
                    Map.entry("effective_trust_status", "TRUSTED"),
                    Map.entry("effective_authorized", true),
                    Map.entry("effective_integrity_verified", true),
                    Map.entry("effective_freshness_status", "CURRENT"),
                    Map.entry("effective_freshness_as_of", assessed),
                    Map.entry("effective_freshness_valid_until", assessed.plusHours(1)),
                    Map.entry("effective_contradiction_status", "NOT_DETECTED"),
                    Map.entry("effective_contradiction_reason", "NO_CONFLICTING_STRUCTURED_CLAIMS"),
                    Map.entry("assessment_origin", "SERVER_DERIVED"),
                    Map.entry("assessment_created_at", assessed)
            );
        }

        private Map<String, Object> citationRow() {
            return Map.ofEntries(
                    Map.entry("citation_id", citationId),
                    Map.entry("assistant_message_id", messageId),
                    Map.entry("ordinal", 0),
                    Map.entry("evidence_id", evidenceId),
                    Map.entry("source_id", sourceId),
                    Map.entry("version_id", versionId),
                    Map.entry("chunk_id", "chunk-1"),
                    Map.entry("content_hash", "c".repeat(64)),
                    Map.entry("excerpt", "A verified source excerpt"),
                    Map.entry("source_name", "Knowledge base"),
                    Map.entry("score", 0.87d)
            );
        }

        private String json(Map<String, Object> values) {
            try {
                return mapper.writeValueAsString(values);
            } catch (Exception error) {
                throw new AssertionError(error);
            }
        }

        private Object sql(InvocationOnMock invocation) {
            String query = invocation.getArgument(0, String.class);
            if (query.contains("INSERT INTO agent_runtime_evidence_claims")) {
                return claimInsert;
            }
            if (query.contains("FROM agent_runtime_evidence_claims")) {
                return claimQuery;
            }
            if (query.contains("INSERT INTO agent_runtime_citation_links")) {
                return citationInsert;
            }
            if (query.contains("FROM agent_runtime_citation_links")) {
                return citationQuery;
            }
            if (query.contains("INSERT INTO agent_runtime_evidence (")) {
                return evidenceInsert;
            }
            if (query.contains("FROM agent_runtime_grounding_evidence")) {
                return evidenceQuery;
            }
            throw new AssertionError("Unexpected SQL: " + query);
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Object claimInsert(InvocationOnMock invocation) {
            BiFunction<Row, RowMetadata, Object> mapper = invocation.getArgument(0);
            if (!claimInsertReturnsValue) {
                return fetch(Mono.empty(), Flux.empty());
            }
            Object mapped = mapper.apply(row(Map.of("claim_fingerprint", existingClaimFingerprint)), mock(RowMetadata.class));
            return fetch(Mono.just(mapped), Flux.just(mapped));
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Object one(InvocationOnMock invocation, Map<String, Object> values) {
            BiFunction<Row, RowMetadata, Object> mapper = invocation.getArgument(0);
            Object mapped = mapper.apply(row(values), mock(RowMetadata.class));
            return fetch(Mono.just(mapped), Flux.just(mapped));
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Object rows(InvocationOnMock invocation, List<Map<String, Object>> sourceRows) {
            BiFunction<Row, RowMetadata, Object> mapper = invocation.getArgument(0);
            List<Object> mapped = sourceRows.stream()
                    .map(values -> mapper.apply(row(values), mock(RowMetadata.class)))
                    .toList();
            Mono<Object> first = mapped.isEmpty() ? Mono.empty() : Mono.just(mapped.getFirst());
            return fetch(first, Flux.fromIterable(mapped));
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private RowsFetchSpec<Object> fetch(Mono<Object> one, Flux<Object> all) {
            RowsFetchSpec<Object> rows = mock(RowsFetchSpec.class);
            when(rows.one()).thenReturn(one);
            when(rows.all()).thenReturn(all);
            return rows;
        }

        private Row row(Map<String, Object> values) {
            Row row = mock(Row.class);
            when(row.get(anyString(), any())).thenAnswer(invocation -> values.get(invocation.getArgument(0)));
            return row;
        }
    }
}
