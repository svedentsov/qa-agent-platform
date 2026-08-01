package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application
        .PushPersonalizationEvaluationEngine;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ActionMetadata;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .Experiment;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ExperimentArm;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ExperimentPayload;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OutcomeType;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PersonalizationAction;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PersonalizationDecision;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PublishExperimentCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PublishUserContextCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .RecordOutcomeCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .RecordSendEventCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .RegisterActionCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .SendEventType;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .UserContextPayload;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .UserContextSnapshot;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Flux;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushPersonalizationRepositoryTest {

    private static final UUID PROJECT_ID = id("01");
    private static final UUID CONTENT_ID = id("02");
    private static final UUID ROW_EVALUATION_ID = id("03");
    private static final UUID ACTION_ID = id("04");
    private static final UUID EXPERIMENT_ID = id("05");
    private static final UUID CONTEXT_ID = id("06");
    private static final UUID DECISION_ID = id("07");
    private static final UUID SEND_EVENT_ID = id("08");
    private static final UUID OUTCOME_ID = id("09");
    private static final Instant NOW =
            Instant.parse("2026-07-30T08:00:00Z");

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("push_personalization_repository")
                    .withUsername("qa")
                    .withPassword("qa");

    private static PostgresPushPersonalizationRepository repository;

    @BeforeAll
    static void prepareDatabase() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("""
                    CREATE TABLE test_case_projects (
                        id UUID PRIMARY KEY
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_content_revisions (
                        id UUID PRIMARY KEY,
                        project_id UUID NOT NULL
                            REFERENCES test_case_projects(id),
                        content_hash CHAR(64) NOT NULL,
                        content_visibility VARCHAR(24) NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_row_evaluations (
                        id UUID PRIMARY KEY,
                        project_id UUID NOT NULL
                            REFERENCES test_case_projects(id),
                        content_revision_id UUID NOT NULL
                            REFERENCES push_content_revisions(id),
                        status VARCHAR(24) NOT NULL,
                        system_verdict VARCHAR(16)
                    )
                    """);
            statement.execute("""
                    CREATE OR REPLACE FUNCTION
                        reject_pushquality_append_only_mutation()
                    RETURNS trigger
                    LANGUAGE plpgsql
                    AS $$
                    BEGIN
                        RAISE EXCEPTION 'push quality record is append-only'
                            USING ERRCODE = '23514';
                    END
                    $$
                    """);
            statement.execute("""
                    INSERT INTO test_case_projects(id)
                    VALUES ('%s')
                    """.formatted(PROJECT_ID));
            statement.execute("""
                    INSERT INTO push_content_revisions(
                        id, project_id, content_hash, content_visibility
                    ) VALUES ('%s', '%s', repeat('a', 64), 'AVAILABLE')
                    """.formatted(CONTENT_ID, PROJECT_ID));
            statement.execute("""
                    INSERT INTO push_row_evaluations(
                        id, project_id, content_revision_id,
                        status, system_verdict
                    ) VALUES (
                        '%s', '%s', '%s', 'COMPLETED', 'PASS'
                    )
                    """.formatted(
                    ROW_EVALUATION_ID,
                    PROJECT_ID,
                    CONTENT_ID
            ));
            apply(
                    connection,
                    "V494__Create_push_reference_snapshots.sql"
            );
            apply(
                    connection,
                    "V495__Create_push_personalization_online_evaluation.sql"
            );
            statement.execute("""
                    ALTER TABLE push_personalization_decisions
                        ADD COLUMN operation_generation BIGINT NOT NULL
                            DEFAULT 0,
                        ADD COLUMN request_fingerprint VARCHAR(64) NOT NULL
                            DEFAULT repeat('0', 64);
                    ALTER TABLE push_personalization_send_events
                        ADD COLUMN operation_generation BIGINT NOT NULL
                            DEFAULT 0,
                        ADD COLUMN request_fingerprint VARCHAR(64) NOT NULL
                            DEFAULT repeat('0', 64);
                    ALTER TABLE push_personalization_outcomes
                        ADD COLUMN operation_generation BIGINT NOT NULL
                            DEFAULT 0,
                        ADD COLUMN request_fingerprint VARCHAR(64) NOT NULL
                            DEFAULT repeat('0', 64)
                    """);
        }

        ConnectionFactory connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                        + POSTGRES.getPassword() + "@"
                        + POSTGRES.getHost() + ":"
                        + POSTGRES.getMappedPort(5432) + "/"
                        + POSTGRES.getDatabaseName()
        );
        repository = new PostgresPushPersonalizationRepository(
                org.springframework.r2dbc.core.DatabaseClient.create(
                        connectionFactory
                ),
                new ObjectMapper().findAndRegisterModules()
        );
    }

    @BeforeEach
    void clearPersonalizationData() throws SQLException {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    TRUNCATE TABLE
                        push_reference_snapshots,
                        push_user_context_snapshots,
                        push_personalization_actions,
                        push_personalization_experiments
                    CASCADE
                    """);
        }
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void persistsDecisionSendOutcomeAndMatureAnalyticsFacts() {
        PersonalizationAction action = repository.registerAction(
                actionCommand()
        ).block();
        Experiment experiment = repository.publishExperiment(
                experimentCommand()
        ).block();
        assertThat(action).isNotNull();
        assertThat(experiment).isNotNull();

        UserContextSnapshot context = sendSelectingContext(
                experiment,
                action
        );
        UserContextSnapshot persistedContext =
                repository.publishContext(new PublishUserContextCommand(
                        context.id(),
                        context.projectId(),
                        context.subjectKeyHash(),
                        context.payload(),
                        context.payloadHash(),
                        context.createdBy(),
                        context.createdAt(),
                        context.expiresAt()
                )).block();
        assertThat(persistedContext).isNotNull();

        PersonalizationDecision decision =
                new PushPersonalizationEvaluationEngine().decide(
                        DECISION_ID,
                        persistedContext,
                        experiment,
                        Map.of(ACTION_ID, action),
                        null,
                        "1".repeat(64),
                        NOW.minusSeconds(8 * 86_400L)
                );
        assertThat(decision.noSend()).isFalse();
        String decisionFingerprint = "4".repeat(64);
        assertThat(repository.saveDecision(
                decision,
                7L,
                decisionFingerprint
        ).block())
                .isEqualTo(decision);

        String sendFingerprint = "5".repeat(64);
        var send = repository.recordSendEvent(
                new RecordSendEventCommand(
                        SEND_EVENT_ID,
                        PROJECT_ID,
                        DECISION_ID,
                        SendEventType.DISPATCHED,
                        null,
                        "2".repeat(64),
                        8L,
                        sendFingerprint,
                        decision.decidedAt().plusSeconds(60),
                        decision.decidedAt().plusSeconds(60)
                )
        ).block();
        assertThat(send).isNotNull();

        String outcomeFingerprint = "6".repeat(64);
        var outcome = repository.recordOutcome(new RecordOutcomeCommand(
                OUTCOME_ID,
                PROJECT_ID,
                DECISION_ID,
                SEND_EVENT_ID,
                OutcomeType.CONVERSION,
                BigDecimal.ONE,
                "3".repeat(64),
                9L,
                outcomeFingerprint,
                decision.decidedAt().plusSeconds(120),
                decision.decidedAt().plusSeconds(120)
        )).block();
        assertThat(outcome).isNotNull();
        assertThat(count("""
                SELECT count(*)
                  FROM push_personalization_decisions
                 WHERE id = '%s'
                   AND operation_generation = 7
                   AND request_fingerprint = '%s'
                """.formatted(DECISION_ID, decisionFingerprint)))
                .isEqualTo(1);
        assertThat(count("""
                SELECT count(*)
                  FROM push_personalization_send_events
                 WHERE id = '%s'
                   AND operation_generation = 8
                   AND request_fingerprint = '%s'
                """.formatted(SEND_EVENT_ID, sendFingerprint)))
                .isEqualTo(1);
        assertThat(count("""
                SELECT count(*)
                  FROM push_personalization_outcomes
                 WHERE id = '%s'
                   AND operation_generation = 9
                   AND request_fingerprint = '%s'
                """.formatted(OUTCOME_ID, outcomeFingerprint)))
                .isEqualTo(1);

        var aggregates = repository.aggregateOutcomes(
                PROJECT_ID,
                EXPERIMENT_ID,
                OutcomeType.CONVERSION,
                NOW.minusSeconds(7 * 86_400L)
        ).collectList().block();
        assertThat(aggregates).isNotNull();
        assertThat(aggregates)
                .filteredOn(value -> "TREATMENT".equals(
                        value.armCode()
                ))
                .singleElement()
                .satisfies(value -> {
                    assertThat(value.assignedCount()).isEqualTo(1);
                    assertThat(value.observedCount()).isEqualTo(1);
                    assertThat(value.outcomeSum())
                            .isEqualByComparingTo(BigDecimal.ONE);
                });

        var samples = repository.outcomeSamples(
                PROJECT_ID,
                EXPERIMENT_ID,
                OutcomeType.CONVERSION,
                NOW.minusSeconds(7 * 86_400L),
                100
        ).collectList().block();
        assertThat(samples).singleElement()
                .satisfies(value -> assertThat(value.outcomeValue())
                        .isEqualByComparingTo(BigDecimal.ONE));
        assertThat(repository.findDecision(
                PROJECT_ID,
                DECISION_ID
        ).block()).isEqualTo(decision);
    }

    @Test
    void concurrentSameContextPublicationIsIdempotent() {
        UserContextPayload payload = contextPayload("GROCERY");
        Instant createdAt = NOW.minusSeconds(60);
        Instant expiresAt = NOW.plusSeconds(3_600);
        String payloadHash = hash("same-context");
        List<UserContextSnapshot> results = Flux.merge(
                repository.publishContext(new PublishUserContextCommand(
                        id("11"),
                        PROJECT_ID,
                        hash("subject"),
                        payload,
                        payloadHash,
                        "test",
                        createdAt,
                        expiresAt
                )),
                repository.publishContext(new PublishUserContextCommand(
                        id("12"),
                        PROJECT_ID,
                        hash("subject"),
                        payload,
                        payloadHash,
                        "test",
                        createdAt,
                        expiresAt
                ))
        ).collectList().block();

        assertThat(results).hasSize(2);
        assertThat(results)
                .extracting(UserContextSnapshot::id)
                .containsOnly(results.getFirst().id());
        assertThat(count("""
                SELECT count(*)
                  FROM push_user_context_snapshots
                 WHERE project_id = '%s'
                """.formatted(PROJECT_ID))).isEqualTo(1);
    }

    @Test
    void concurrentDistinctContextsReceiveUniqueMonotonicVersions() {
        String subjectHash = hash("concurrent-subject");
        List<UserContextSnapshot> results = Flux.range(0, 16)
                .flatMap(index -> repository.publishContext(
                        new PublishUserContextCommand(
                                UUID.nameUUIDFromBytes(
                                        ("context-" + index).getBytes(
                                                StandardCharsets.UTF_8
                                        )
                                ),
                                PROJECT_ID,
                                subjectHash,
                                contextPayload("TOPIC_" + index),
                                hash("payload-" + index),
                                "test",
                                NOW.minusSeconds(60),
                                NOW.plusSeconds(3_600)
                        )
                ), 16)
                .collectList()
                .block();

        assertThat(results).hasSize(16);
        assertThat(results)
                .extracting(UserContextSnapshot::version)
                .containsExactlyInAnyOrderElementsOf(
                        java.util.stream.IntStream.rangeClosed(1, 16)
                                .boxed()
                                .toList()
                );
    }

    private static RegisterActionCommand actionCommand() {
        return new RegisterActionCommand(
                ACTION_ID,
                PROJECT_ID,
                "action.test",
                ROW_EVALUATION_ID,
                actionMetadata(),
                "b".repeat(64),
                "test",
                NOW.minusSeconds(12 * 86_400L)
        );
    }

    private static PublishExperimentCommand experimentCommand() {
        return new PublishExperimentCommand(
                EXPERIMENT_ID,
                PROJECT_ID,
                new ExperimentPayload(
                        "push-personalization-experiment-v1",
                        "TEST_HOLDOUT",
                        "Test holdout",
                        OutcomeType.CONVERSION,
                        50,
                        NOW.minusSeconds(10 * 86_400L),
                        NOW.plusSeconds(86_400L),
                        List.of(
                                new ExperimentArm(
                                        "TREATMENT",
                                        ACTION_ID,
                                        false,
                                        5_000
                                ),
                                new ExperimentArm(
                                        "HOLDOUT",
                                        null,
                                        true,
                                        5_000
                                )
                        )
                ),
                "c".repeat(64),
                "test",
                NOW.minusSeconds(12 * 86_400L)
        );
    }

    private static UserContextSnapshot sendSelectingContext(
            Experiment experiment,
            PersonalizationAction action
    ) {
        PushPersonalizationEvaluationEngine engine =
                new PushPersonalizationEvaluationEngine();
        for (int candidate = 0; candidate < 10_000; candidate++) {
            UserContextSnapshot context = new UserContextSnapshot(
                    CONTEXT_ID,
                    PROJECT_ID,
                    1,
                    hash("subject-" + candidate),
                    contextPayload("GROCERY"),
                    hash("context-" + candidate),
                    "test",
                    NOW.minusSeconds(9 * 86_400L),
                    NOW.plusSeconds(86_400L)
            );
            PersonalizationDecision decision = engine.decide(
                    UUID.randomUUID(),
                    context,
                    experiment,
                    Map.of(ACTION_ID, action),
                    null,
                    "f".repeat(64),
                    NOW.minusSeconds(8 * 86_400L)
            );
            if (!decision.noSend()) {
                return context;
            }
        }
        throw new IllegalStateException(
                "Could not find deterministic treatment assignment"
        );
    }

    private static UserContextPayload contextPayload(String topic) {
        return new UserContextPayload(
                "push-user-context-v1",
                "ru-RU",
                List.of("LOYAL_CUSTOMER"),
                List.of(topic),
                List.of(),
                List.of("MARKETING_ALLOWED"),
                Map.of(),
                false
        );
    }

    private static ActionMetadata actionMetadata() {
        return new ActionMetadata(
                "push-personalization-action-v1",
                "ru-RU",
                List.of("GROCERY"),
                List.of("LOYAL_CUSTOMER"),
                List.of("MARKETING_ALLOWED"),
                Map.of()
        );
    }

    private static Connection jdbc() throws SQLException {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        );
    }

    private static void apply(Connection connection, String migration)
            throws Exception {
        try (InputStream stream =
                     PostgresPushPersonalizationRepositoryTest.class
                             .getResourceAsStream(
                                     "/db/migration/" + migration
                             )) {
            if (stream == null) {
                throw new IllegalStateException(
                        "Migration not found: " + migration
                );
            }
            try (Statement statement = connection.createStatement()) {
                statement.execute(new String(
                        stream.readAllBytes(),
                        StandardCharsets.UTF_8
                ));
            }
        }
    }

    private static long count(String sql) {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getLong(1);
        } catch (SQLException error) {
            throw new IllegalStateException(error);
        }
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256")
                            .digest(value.getBytes(StandardCharsets.UTF_8))
            );
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static UUID id(String suffix) {
        return UUID.fromString(
                "90000000-0000-0000-0000-0000000000" + suffix
        );
    }
}
