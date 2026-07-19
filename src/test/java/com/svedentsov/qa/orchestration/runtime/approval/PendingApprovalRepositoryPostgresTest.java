package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.agent.orchestration.model.ApprovalStatus;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.agent.orchestration.repository.PendingApprovalRepository;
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

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataR2dbcTest
@Import(DataR2dbcSliceSupportConfig.class)
@Testcontainers(disabledWithoutDocker = true)
class PendingApprovalRepositoryPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("spring.r2dbc.url", () ->
                "r2dbc:postgresql://%s:%d/%s".formatted(
                        postgres.getHost(), postgres.getFirstMappedPort(), postgres.getDatabaseName()
                ));
        registry.add("spring.r2dbc.username", postgres::getUsername);
        registry.add("spring.r2dbc.password", postgres::getPassword);
    }

    @Autowired
    private DatabaseClient databaseClient;

    @Autowired
    private PendingApprovalRepository repository;

    @BeforeEach
    void initSchema() {
        databaseClient.sql("""
                CREATE TABLE IF NOT EXISTS pending_approvals
                (
                    id UUID PRIMARY KEY,
                    action_to_approve TEXT NOT NULL,
                    approver VARCHAR(255),
                    context TEXT,
                    status VARCHAR(32) NOT NULL,
                    created_at TIMESTAMPTZ NOT NULL,
                    expires_at TIMESTAMPTZ,
                    approved_by VARCHAR(255),
                    approved_at TIMESTAMPTZ,
                    rejected_by VARCHAR(255),
                    rejected_at TIMESTAMPTZ,
                    rejection_reason TEXT,
                    comment TEXT,
                    test_case_id UUID,
                    project_id UUID,
                    approval_type VARCHAR(32)
                )
                """).then().block();
        databaseClient.sql("DELETE FROM pending_approvals").then().block();
    }

    @Test
    void staleApplicationTimestampCannotApproveAnAlreadyExpiredRow() {
        UUID id = insert(Instant.now().minusSeconds(5));

        PendingApproval result = repository.approveByUuid(
                id.toString(),
                ApprovalStatus.APPROVED.name(),
                "reviewer",
                Instant.EPOCH,
                "stale caller timestamp"
        ).block();

        assertThat(result).isNull();
        assertThat(status(id)).isEqualTo(ApprovalStatus.PENDING.name());
    }

    @Test
    void lateExpirationCannotOverwriteAnApprovedWinner() {
        UUID id = insert(Instant.now().plusSeconds(60));
        PendingApproval approved = repository.approveByUuid(
                id.toString(),
                ApprovalStatus.APPROVED.name(),
                "reviewer",
                Instant.now(),
                "approved"
        ).block();
        assertThat(approved).isNotNull();

        databaseClient.sql("UPDATE pending_approvals SET expires_at = CURRENT_TIMESTAMP - interval '1 second' WHERE id = :id")
                .bind("id", id)
                .then()
                .block();
        PendingApproval expired = repository.expirePendingByUuid(id.toString()).block();

        assertThat(expired).isNull();
        assertThat(status(id)).isEqualTo(ApprovalStatus.APPROVED.name());
    }

    private UUID insert(Instant expiresAt) {
        UUID id = UUID.randomUUID();
        databaseClient.sql("""
                        INSERT INTO pending_approvals
                            (id, action_to_approve, context, status, created_at, expires_at)
                        VALUES (:id, 'runtime action', '{"source":"agent-runtime"}', 'PENDING', CURRENT_TIMESTAMP, :expiresAt)
                        """)
                .bind("id", id)
                .bind("expiresAt", expiresAt)
                .then()
                .block();
        return id;
    }

    private String status(UUID id) {
        return databaseClient.sql("SELECT status FROM pending_approvals WHERE id = :id")
                .bind("id", id)
                .map((row, metadata) -> row.get("status", String.class))
                .one()
                .block();
    }
}
