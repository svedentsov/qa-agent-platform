package com.svedentsov.qa.orchestration.runtime.source;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.testsupport.DataR2dbcSliceSupportConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.data.r2dbc.DataR2dbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataR2dbcTest
@Import(DataR2dbcSliceSupportConfig.class)
@Testcontainers(disabledWithoutDocker = true)
class SourceRegistryRepositoryIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("spring.r2dbc.url", () ->
                "r2dbc:postgresql://%s:%d/%s".formatted(
                        postgres.getHost(),
                        postgres.getFirstMappedPort(),
                        postgres.getDatabaseName()
                ));
        registry.add("spring.r2dbc.username", postgres::getUsername);
        registry.add("spring.r2dbc.password", postgres::getPassword);
    }

    @Autowired
    private DatabaseClient databaseClient;

    private SourceRegistryRepository repository;

    @BeforeEach
    void setUpSchema() {
        repository = new SourceRegistryRepository(databaseClient, new ObjectMapper());
        databaseClient.sql("DROP FUNCTION IF EXISTS agent_source_effective_reader_ids(UUID)")
                .then().block();
        databaseClient.sql("DROP TABLE IF EXISTS agent_session_artifact_bindings").then().block();
        databaseClient.sql("DROP TABLE IF EXISTS knowledge_space_memberships").then().block();
        databaseClient.sql("DROP TABLE IF EXISTS agent_source_grants").then().block();
        databaseClient.sql("DROP TABLE IF EXISTS agent_source_versions").then().block();
        databaseClient.sql("DROP TABLE IF EXISTS agent_sources").then().block();
        databaseClient.sql("DROP TABLE IF EXISTS chat_messages").then().block();
        databaseClient.sql("DROP TABLE IF EXISTS agent_chat_branches").then().block();
        databaseClient.sql("DROP TABLE IF EXISTS chat_sessions").then().block();
        databaseClient.sql("""
                CREATE TABLE chat_sessions (
                    session_id UUID PRIMARY KEY
                )
                """).then().block();
        databaseClient.sql("""
                CREATE TABLE agent_chat_branches (
                    branch_id UUID PRIMARY KEY,
                    session_id UUID NOT NULL REFERENCES chat_sessions(session_id),
                    active BOOLEAN NOT NULL,
                    UNIQUE (session_id, branch_id)
                )
                """).then().block();
        databaseClient.sql("""
                CREATE TABLE chat_messages (
                    id UUID PRIMARY KEY,
                    session_id UUID NOT NULL REFERENCES chat_sessions(session_id),
                    role VARCHAR(50) NOT NULL
                )
                """).then().block();
        databaseClient.sql("""
                CREATE TABLE agent_sources (
                    source_id UUID PRIMARY KEY,
                    owner_id VARCHAR(255) NOT NULL,
                    tenant_id VARCHAR(120),
                    project_id UUID,
                    space_id UUID,
                    access_scope VARCHAR(20) NOT NULL,
                    display_name VARCHAR(1024) NOT NULL,
                    normalized_name VARCHAR(1024) NOT NULL,
                    aliases JSONB NOT NULL,
                    current_version_id UUID,
                    created_at TIMESTAMPTZ NOT NULL,
                    updated_at TIMESTAMPTZ NOT NULL,
                    deleted_at TIMESTAMPTZ
                )
                """).then().block();
        databaseClient.sql("""
                CREATE TABLE agent_source_grants (
                    source_id UUID NOT NULL,
                    grantee_user_id UUID NOT NULL,
                    permission VARCHAR(16) NOT NULL,
                    revoked_at TIMESTAMPTZ
                )
                """).then().block();
        databaseClient.sql("""
                CREATE TABLE knowledge_space_memberships (
                    space_id UUID NOT NULL,
                    user_id UUID NOT NULL,
                    permission VARCHAR(16) NOT NULL,
                    revoked_at TIMESTAMPTZ
                )
                """).then().block();
        databaseClient.sql("""
                CREATE FUNCTION agent_source_effective_reader_ids(requested_source_id UUID)
                RETURNS JSONB
                LANGUAGE sql
                STABLE
                AS $$
                    SELECT COALESCE(
                        jsonb_agg(reader.user_id::TEXT ORDER BY reader.user_id),
                        '[]'::JSONB
                    )
                    FROM (
                        SELECT grant_row.grantee_user_id AS user_id
                        FROM agent_source_grants grant_row
                        WHERE grant_row.source_id = requested_source_id
                          AND grant_row.permission = 'READ'
                          AND grant_row.revoked_at IS NULL
                        UNION
                        SELECT membership.user_id
                        FROM agent_sources source
                        JOIN knowledge_space_memberships membership
                          ON membership.space_id = source.space_id
                         AND membership.permission = 'READ'
                         AND membership.revoked_at IS NULL
                        WHERE source.source_id = requested_source_id
                          AND source.deleted_at IS NULL
                    ) reader
                $$
                """).then().block();
        databaseClient.sql("""
                CREATE TABLE agent_source_versions (
                    version_id UUID PRIMARY KEY,
                    source_id UUID NOT NULL REFERENCES agent_sources(source_id),
                    version_number BIGINT NOT NULL,
                    content_hash VARCHAR(64) NOT NULL,
                    content_hash_algorithm VARCHAR(16) NOT NULL,
                    storage_uri TEXT NOT NULL,
                    mime_type VARCHAR(255) NOT NULL,
                    content_size_bytes BIGINT NOT NULL,
                    status VARCHAR(32) NOT NULL,
                    failure_code VARCHAR(64),
                    failure_message TEXT,
                    created_at TIMESTAMPTZ NOT NULL,
                    updated_at TIMESTAMPTZ NOT NULL,
                    ready_at TIMESTAMPTZ,
                    deleted_at TIMESTAMPTZ,
                    UNIQUE (source_id, version_id)
                )
                """).then().block();
        databaseClient.sql("""
                CREATE TABLE agent_session_artifact_bindings (
                    binding_id UUID PRIMARY KEY,
                    session_id UUID NOT NULL REFERENCES chat_sessions(session_id),
                    branch_id UUID NOT NULL,
                    turn_id UUID NOT NULL,
                    source_id UUID NOT NULL,
                    version_id UUID NOT NULL,
                    owner_id VARCHAR(255) NOT NULL,
                    tenant_id VARCHAR(120),
                    project_id UUID,
                    space_id UUID,
                    access_scope VARCHAR(20) NOT NULL,
                    binding_type VARCHAR(20) NOT NULL,
                    alias_at_bind_time VARCHAR(1024) NOT NULL,
                    bound_by VARCHAR(20) NOT NULL,
                    bound_by_actor_id VARCHAR(255),
                    active BOOLEAN NOT NULL,
                    created_at TIMESTAMPTZ NOT NULL,
                    last_used_at TIMESTAMPTZ,
                    deactivated_at TIMESTAMPTZ,
                    CONSTRAINT uq_agent_session_artifact_binding_dedup
                        UNIQUE (session_id, branch_id, turn_id, source_id, version_id, binding_type),
                    FOREIGN KEY (source_id, version_id)
                        REFERENCES agent_source_versions(source_id, version_id)
                )
                """).then().block();
    }

    @Test
    void roundTripsCurrentRowsAndIdempotentlyRefreshesOnlyBindingLifecycle() {
        UUID sessionId = UUID.randomUUID();
        UUID branchId = AgentRuntimeCorrelationIds.defaultBranchIdForSession(sessionId);
        UUID turnId = UUID.randomUUID();
        UUID assistantMessageId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        Instant now = Instant.parse("2026-07-09T12:00:00Z");
        seed(sessionId, turnId, sourceId, versionId);
        databaseClient.sql("INSERT INTO chat_messages(id, session_id, role) VALUES (:id, :sessionId, 'ASSISTANT')")
                .bind("id", assistantMessageId)
                .bind("sessionId", sessionId)
                .then().block();

        SourceBindingInsert first = insert(
                UUID.randomUUID(), sessionId, branchId, turnId, sourceId, versionId, "guide.pdf", now
        );
        SourceBindingInsert refresh = insert(
                UUID.randomUUID(), sessionId, branchId, turnId, sourceId, versionId, "guide-latest.pdf", now.plusSeconds(1)
        );

        StepVerifier.create(repository.lockSourceById(sourceId)
                        .flatMap(source -> repository.lockVersion(source.sourceId(), versionId))
                        .then(repository.upsertBinding(first))
                        .flatMap(saved -> repository.upsertBinding(refresh))
                        .then(repository.loadActiveSessionSnapshot(sessionId)))
                .assertNext(snapshot -> {
                    assertThat(snapshot.sources()).singleElement().satisfies(source -> {
                        assertThat(source.sourceId()).isEqualTo(sourceId);
                        assertThat(source.aliases()).containsExactly("guide.pdf", "guide");
                    });
                    assertThat(snapshot.versions()).singleElement().satisfies(version -> {
                        assertThat(version.versionId()).isEqualTo(versionId);
                        assertThat(version.storageUri()).isEqualTo("file:///registry/guide.pdf");
                    });
                    assertThat(snapshot.bindings()).singleElement().satisfies(binding -> {
                        assertThat(binding.bindingId()).isEqualTo(first.bindingId());
                        assertThat(binding.aliasAtBindTime()).isEqualTo("guide.pdf");
                        assertThat(binding.lastUsedAt()).isEqualTo(refresh.createdAt());
                    });
                })
                .verifyComplete();

        StepVerifier.create(repository.userMessageBelongsToSession(sessionId, branchId))
                .expectNext(false)
                .verifyComplete();
        StepVerifier.create(repository.userMessageBelongsToSession(sessionId, turnId))
                .expectNext(true)
                .verifyComplete();
        StepVerifier.create(repository.userMessageBelongsToSession(sessionId, assistantMessageId))
                .expectNext(false)
                .verifyComplete();
    }

    private void seed(UUID sessionId, UUID turnId, UUID sourceId, UUID versionId) {
        databaseClient.sql("INSERT INTO chat_sessions(session_id) VALUES (:sessionId)")
                .bind("sessionId", sessionId)
                .then().block();
        databaseClient.sql("""
                        INSERT INTO agent_chat_branches(branch_id, session_id, active)
                        VALUES (:branchId, :sessionId, TRUE)
                        """)
                .bind("branchId", AgentRuntimeCorrelationIds.defaultBranchIdForSession(sessionId))
                .bind("sessionId", sessionId)
                .then().block();
        databaseClient.sql("INSERT INTO chat_messages(id, session_id, role) VALUES (:id, :sessionId, 'USER')")
                .bind("id", turnId)
                .bind("sessionId", sessionId)
                .then().block();
        databaseClient.sql("""
                        INSERT INTO agent_sources(
                            source_id, owner_id, access_scope, display_name, normalized_name,
                            aliases, current_version_id, created_at, updated_at
                        ) VALUES (
                            :sourceId, 'alice-id', 'OWNER', 'guide.pdf', 'guide.pdf',
                            CAST('["guide.pdf", "guide"]' AS JSONB), :versionId, now(), now()
                        )
                        """)
                .bind("sourceId", sourceId)
                .bind("versionId", versionId)
                .then().block();
        databaseClient.sql("""
                        INSERT INTO agent_source_versions(
                            version_id, source_id, version_number, content_hash, content_hash_algorithm,
                            storage_uri, mime_type, content_size_bytes, status, created_at, updated_at, ready_at
                        ) VALUES (
                            :versionId, :sourceId, 1, :hash, 'SHA-256',
                            'file:///registry/guide.pdf', 'application/pdf', 42, 'READY', now(), now(), now()
                        )
                        """)
                .bind("versionId", versionId)
                .bind("sourceId", sourceId)
                .bind("hash", "a".repeat(64))
                .then().block();
    }

    private static SourceBindingInsert insert(
            UUID bindingId,
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            UUID sourceId,
            UUID versionId,
            String alias,
            Instant now
    ) {
        return new SourceBindingInsert(
                bindingId,
                sessionId,
                branchId,
                turnId,
                sourceId,
                versionId,
                "alice-id",
                null,
                null,
                null,
                SourceAccessScope.OWNER,
                SourceBindingType.EXPLICIT,
                alias,
                SourceBindingActor.USER,
                "alice-id",
                now
        );
    }
}
