package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyPort.CreateDraft;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyPort.PublishRecommendedPolicies;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyPort.RecommendedPolicyMutation;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyPort.StoredPolicy;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricCode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.PolicyStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.RiskMode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TaskType;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushEvaluatorQualityPolicyRepository;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PostgresPushEvaluatorQualityPolicyRepositoryPostgresTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "73700000-0000-0000-0000-000000000001"
    );
    private static final String EVALUATOR = "MESSAGE_CLARITY";
    private static final String ACTOR = "qa-policy-owner";
    private static final String HASH_A = "a".repeat(64);
    private static final String HASH_B = "b".repeat(64);
    private static final String REQUEST_A = "c".repeat(64);
    private static final String REQUEST_B = "d".repeat(64);
    private static final String KEY_A = "e".repeat(64);
    private static final String KEY_B = "f".repeat(64);
    private static final String KEY_C = "1".repeat(64);
    private static final String KEY_D = "2".repeat(64);
    private static final Instant T0 = Instant.parse("2026-08-30T08:00:00Z");
    private static final DockerImageName PGVECTOR_IMAGE = DockerImageName
        .parse("pgvector/pgvector:pg16")
        .asCompatibleSubstituteFor("postgres");
    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(PGVECTOR_IMAGE)
            .withDatabaseName("qa_evaluator_quality_policy")
            .withUsername("qa")
            .withPassword("qa");

    private static PostgresPushEvaluatorQualityPolicyRepository repository;

    @BeforeAll
    static void prepareDatabase() throws SQLException {
        POSTGRES.start();
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        Flyway flyway = Flyway.configure()
            .dataSource(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
            )
            .locations("classpath:db/migration")
            .load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
        seedProject();
        ConnectionFactory connectionFactory = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/" + POSTGRES.getDatabaseName()
        );
        DatabaseClient database = DatabaseClient.create(connectionFactory);
        repository = new PostgresPushEvaluatorQualityPolicyRepository(
            database,
            new ObjectMapper().findAndRegisterModules(),
            new R2dbcTransactionManager(connectionFactory)
        );
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void createsAndPublishesImmutableVersionsWithDurableIdempotency()
        throws SQLException {
        StoredPolicy first = repository.createDraft(command(
            UUID.fromString("73700000-0000-0000-0000-000000000011"),
            HASH_A, KEY_A, REQUEST_A
        )).block();
        StoredPolicy replay = repository.createDraft(command(
            UUID.fromString("73700000-0000-0000-0000-000000000012"),
            HASH_A, KEY_A, REQUEST_A
        )).block();
        StoredPolicy mismatch = repository.createDraft(command(
            UUID.fromString("73700000-0000-0000-0000-000000000013"),
            HASH_B, KEY_A, REQUEST_B
        )).block();
        StoredPolicy second = repository.createDraft(command(
            UUID.fromString("73700000-0000-0000-0000-000000000014"),
            HASH_B, KEY_B, REQUEST_B
        )).block();

        assertThat(first).isNotNull();
        assertThat(first.version()).isOne();
        assertThat(first.status()).isEqualTo(PolicyStatus.DRAFT);
        assertThat(replay).isNotNull();
        assertThat(replay.id()).isEqualTo(first.id());
        assertThat(mismatch).isNull();
        assertThat(second).isNotNull();
        assertThat(second.version()).isEqualTo(2);

        StoredPolicy firstPublished = repository.publish(
            PROJECT_ID, EVALUATOR, 1, HASH_A, ACTOR, KEY_C,
            REQUEST_A, UUID.randomUUID(), T0.plusSeconds(10)
        ).block();
        StoredPolicy publishReplay = repository.publish(
            PROJECT_ID, EVALUATOR, 1, HASH_A, ACTOR, KEY_C,
            REQUEST_A, UUID.randomUUID(), T0.plusSeconds(20)
        ).block();
        StoredPolicy secondPublished = repository.publish(
            PROJECT_ID, EVALUATOR, 2, HASH_B, ACTOR, KEY_D,
            REQUEST_B, UUID.randomUUID(), T0.plusSeconds(30)
        ).block();

        assertThat(firstPublished).isNotNull();
        assertThat(firstPublished.status()).isEqualTo(PolicyStatus.PUBLISHED);
        assertThat(publishReplay).isNotNull();
        assertThat(publishReplay.id()).isEqualTo(firstPublished.id());
        assertThat(secondPublished).isNotNull();
        assertThat(secondPublished.status()).isEqualTo(PolicyStatus.PUBLISHED);
        assertThat(repository.find(PROJECT_ID, EVALUATOR, 1).block().status())
            .isEqualTo(PolicyStatus.RETIRED);
        assertThat(repository.find(PROJECT_ID, EVALUATOR, 2).block().status())
            .isEqualTo(PolicyStatus.PUBLISHED);
        assertThat(activePolicyCount()).isOne();
        assertThat(policyCount()).isEqualTo(2);
        assertThat(receiptCount()).isEqualTo(4);
    }

    @Test
    void publishesRecommendedSetAtomicallyAndFencesConcurrentPolicyChanges()
        throws SQLException {
        String existingCode = "GOLDEN_POLICY_EXISTING";
        String newCode = "GOLDEN_POLICY_NEW";
        String rollbackCode = "GOLDEN_POLICY_ROLLBACK";
        String oldHash = "3".repeat(64);
        String replacementHash = "4".repeat(64);
        String newHash = "5".repeat(64);

        StoredPolicy oldDraft = repository.createDraft(new CreateDraft(
            UUID.fromString("73700000-0000-0000-0000-000000000031"),
            PROJECT_ID, existingCode, TaskType.BINARY, RiskMode.BALANCED,
            MetricCode.F1, new ObjectMapper().createObjectNode()
                .put("primaryMetric", "F1"), oldHash, ACTOR,
            "3".repeat(64), oldHash, UUID.randomUUID(), T0
        )).block();
        assertThat(oldDraft).isNotNull();
        StoredPolicy oldPublished = repository.publish(
            PROJECT_ID, existingCode, oldDraft.version(), oldHash, ACTOR,
            "4".repeat(64), oldHash, UUID.randomUUID(), T0.plusSeconds(1)
        ).block();
        assertThat(oldPublished).isNotNull();

        List<RecommendedPolicyMutation> mutations = List.of(
            mutation(
                UUID.fromString("73700000-0000-0000-0000-000000000032"),
                existingCode, replacementHash, oldPublished.id(), oldHash,
                "5", "6", "7"
            ),
            mutation(
                UUID.fromString("73700000-0000-0000-0000-000000000033"),
                newCode, newHash, null, null, "8", "9", "a"
            )
        );
        PublishRecommendedPolicies command = new PublishRecommendedPolicies(
            UUID.fromString("73700000-0000-0000-0000-000000000034"),
            PROJECT_ID, ACTOR, "b".repeat(64), "c".repeat(64),
            UUID.randomUUID(), T0.plusSeconds(2), mutations
        );

        var result = repository.publishRecommended(command).block();
        var replay = repository.publishRecommended(command).block();

        assertThat(result).isNotNull();
        assertThat(result.idempotentReplay()).isFalse();
        assertThat(result.policies()).hasSize(2)
            .allSatisfy(value -> assertThat(value.status())
                .isEqualTo(PolicyStatus.PUBLISHED));
        assertThat(replay).isNotNull();
        assertThat(replay.idempotentReplay()).isTrue();
        assertThat(replay.policies()).extracting(StoredPolicy::id)
            .containsExactlyElementsOf(
                result.policies().stream().map(StoredPolicy::id).toList()
            );
        assertThat(repository.findPublished(PROJECT_ID, existingCode).block()
            .contentHash()).isEqualTo(replacementHash);
        assertThat(repository.findPublished(PROJECT_ID, newCode).block()
            .contentHash()).isEqualTo(newHash);
        assertThat(count("""
            SELECT count(*)
              FROM push_evaluator_quality_policy_versions
             WHERE project_id = '73700000-0000-0000-0000-000000000001'
               AND evaluator_code = 'GOLDEN_POLICY_EXISTING'
               AND status = 'RETIRED'
            """)).isOne();

        var unsafe = new PublishRecommendedPolicies(
            UUID.fromString("73700000-0000-0000-0000-000000000035"),
            PROJECT_ID, ACTOR, "d".repeat(64), "e".repeat(64),
            UUID.randomUUID(), T0.plusSeconds(3), List.of(
                mutation(
                    UUID.fromString("73700000-0000-0000-0000-000000000036"),
                    rollbackCode, "6".repeat(64), null, null,
                    "f", "0", "1"
                ),
                mutation(
                    UUID.fromString("73700000-0000-0000-0000-000000000037"),
                    existingCode, "7".repeat(64), UUID.randomUUID(),
                    replacementHash, "2", "3", "4"
                )
            )
        );
        assertThatThrownBy(() -> repository.publishRecommended(unsafe).block())
            .hasMessage("GOLDEN_RECOMMENDED_POLICY_CURRENT_VERSION_CHANGED");
        assertThat(repository.findPublished(PROJECT_ID, rollbackCode).block())
            .isNull();
    }

    private static RecommendedPolicyMutation mutation(
        UUID id,
        String evaluatorCode,
        String contentHash,
        UUID expectedId,
        String expectedHash,
        String createKey,
        String publishKey,
        String publishRequest
    ) {
        return new RecommendedPolicyMutation(
            id, evaluatorCode, TaskType.BINARY, RiskMode.BALANCED,
            MetricCode.F1, new ObjectMapper().createObjectNode()
                .put("primaryMetric", "F1"), contentHash,
            expectedId, expectedHash,
            createKey.repeat(64), publishKey.repeat(64),
            publishRequest.repeat(64)
        );
    }

    private static CreateDraft command(
        UUID id,
        String contentHash,
        String idempotencyHash,
        String requestHash
    ) {
        return new CreateDraft(
            id, PROJECT_ID, EVALUATOR, TaskType.BINARY, RiskMode.FN_SENSITIVE,
            MetricCode.F1, new ObjectMapper().createObjectNode()
                .put("primaryMetric", "F1"), contentHash, ACTOR,
            idempotencyHash, requestHash, UUID.randomUUID(), T0
        );
    }

    private static void seedProject() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES ('73700000-0000-0000-0000-000000000001',
                        'Evaluator quality policy test', 'qa-policy-owner')
                """);
        }
    }

    private static long activePolicyCount() throws SQLException {
        return count("""
            SELECT COUNT(*)
              FROM push_evaluator_quality_policy_versions
             WHERE project_id = '73700000-0000-0000-0000-000000000001'
               AND evaluator_code = 'MESSAGE_CLARITY'
               AND status = 'PUBLISHED'
            """);
    }

    private static long policyCount() throws SQLException {
        return count("""
            SELECT COUNT(*)
              FROM push_evaluator_quality_policy_versions
             WHERE evaluator_code = 'MESSAGE_CLARITY'
            """);
    }

    private static long receiptCount() throws SQLException {
        return count("""
            SELECT COUNT(*)
              FROM push_evaluator_quality_command_receipts
             WHERE idempotency_key_hash IN (
                 repeat('e', 64), repeat('f', 64),
                 repeat('1', 64), repeat('2', 64)
             )
            """);
    }

    private static long count(String sql) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
    }
}
