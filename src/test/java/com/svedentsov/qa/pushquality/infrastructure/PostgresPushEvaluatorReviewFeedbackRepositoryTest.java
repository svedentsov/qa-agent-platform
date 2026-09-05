package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorReviewFeedbackContracts
        .CreateReviewFeedbackCommand;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorReviewFeedbackContracts
        .EvaluatorLink;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorReviewFeedbackContracts
        .ReviewerSentiment;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PostgresPushEvaluatorReviewFeedbackRepositoryTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "92a32e7d-7dee-4da3-8607-db7f4279a28a"
    );
    private static final UUID VERSION_ID = UUID.fromString(
        "151a9b8f-b9e4-4857-8109-183e4079ade5"
    );
    private static final String CODE = "TOV_PRODUCT_SCENARIO_FIT";
    private static final Instant NOW = Instant.parse(
        "2026-09-03T10:53:27Z"
    );
    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("push_evaluator_review_feedback")
            .withUsername("qa")
            .withPassword("qa");

    private static PostgresPushEvaluatorReviewFeedbackRepository repository;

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
                CREATE TABLE push_evaluator_template_definitions (
                    evaluator_code VARCHAR(120) PRIMARY KEY
                )
                """);
            statement.execute("""
                CREATE TABLE push_evaluator_template_versions (
                    id UUID PRIMARY KEY,
                    evaluator_code VARCHAR(120) NOT NULL
                        REFERENCES push_evaluator_template_definitions(
                            evaluator_code
                        ),
                    UNIQUE (id, evaluator_code)
                )
                """);
            apply(connection, "V767__Add_push_evaluator_review_feedback.sql");
            statement.execute("INSERT INTO test_case_projects VALUES ('"
                + PROJECT_ID + "')");
            statement.execute("INSERT INTO push_evaluator_template_definitions"
                + " VALUES ('" + CODE + "')");
            statement.execute("INSERT INTO push_evaluator_template_versions"
                + " VALUES ('" + VERSION_ID + "', '" + CODE + "')");
        }
        var connectionFactory = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/"
                + POSTGRES.getDatabaseName()
        );
        repository = new PostgresPushEvaluatorReviewFeedbackRepository(
            DatabaseClient.create(connectionFactory)
        );
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void createsListsAndSupersedesWithoutMutatingHistory() throws Exception {
        CreateReviewFeedbackCommand original = command(null, "1", NOW);
        var created = repository.create(original).block();

        assertThat(created).isNotNull();
        assertThat(created.created()).isTrue();
        assertThat(created.feedback().evaluatorLinks()).containsExactly(
            new EvaluatorLink(CODE, VERSION_ID)
        );
        assertThat(repository.listActive(
            PROJECT_ID,
            CODE,
            null,
            null,
            20
        ).collectList().block()).singleElement().satisfies(value -> {
            assertThat(value.id()).isEqualTo(original.id());
            assertThat(value.sourceRowNumber()).isEqualTo(2);
            assertThat(value.reviewerComment()).contains("содержание");
        });

        CreateReviewFeedbackCommand successor = command(
            original.id(),
            "2",
            NOW.plusSeconds(1)
        );
        var superseded = repository.create(successor).block();

        assertThat(superseded).isNotNull();
        assertThat(superseded.created()).isTrue();
        assertThat(repository.findActive(
            PROJECT_ID,
            CODE,
            original.id()
        ).block()).isNull();
        assertThat(repository.listActive(
            PROJECT_ID,
            CODE,
            null,
            null,
            20
        ).collectList().block())
            .extracting(value -> value.id())
            .containsExactly(successor.id());
        assertThat(queryInt(
            "SELECT count(*) FROM push_evaluator_review_feedback"
        )).isEqualTo(2);
    }

    @Test
    void replaysIdempotentCreateAndRejectsMutation() throws Exception {
        CreateReviewFeedbackCommand command = command(null, "3", NOW.plusSeconds(2));
        var first = repository.create(command).block();
        var replay = repository.create(command).block();

        assertThat(first).isNotNull();
        assertThat(replay).isNotNull();
        assertThat(replay.created()).isFalse();
        assertThat(replay.feedback().id()).isEqualTo(first.feedback().id());

        assertThatThrownBy(() -> execute(
            "UPDATE push_evaluator_review_feedback"
                + " SET reviewer_comment = 'mutation'"
                + " WHERE id = '" + command.id() + "'"
        )).isInstanceOf(SQLException.class)
            .extracting(error -> ((SQLException) error).getSQLState())
            .isEqualTo("23514");
    }

    @Test
    void grantsRuntimeOnlyReadAndAppendPrivileges() throws Exception {
        assertThat(queryInt("""
            SELECT count(*)
              FROM information_schema.role_table_grants
             WHERE grantee = 'qa_runtime'
               AND table_name IN (
                   'push_evaluator_review_feedback',
                   'push_evaluator_review_feedback_links'
               )
               AND privilege_type IN ('SELECT', 'INSERT')
            """)).isEqualTo(4);
        assertThat(queryInt("""
            SELECT count(*)
              FROM information_schema.role_table_grants
             WHERE grantee = 'qa_runtime'
               AND table_name IN (
                   'push_evaluator_review_feedback',
                   'push_evaluator_review_feedback_links'
               )
               AND privilege_type IN ('UPDATE', 'DELETE', 'TRUNCATE')
            """)).isZero();
    }

    @Test
    void storesPositiveFeedbackWithoutInventingReviewerComment() {
        CreateReviewFeedbackCommand command = command(
            null,
            "4",
            NOW.plusSeconds(3),
            ReviewerSentiment.LIKE,
            null
        );

        var created = repository.create(command).block();

        assertThat(created).isNotNull();
        assertThat(created.feedback().sentiment())
            .isEqualTo(ReviewerSentiment.LIKE);
        assertThat(created.feedback().reviewerComment()).isNull();
    }

    private static CreateReviewFeedbackCommand command(
        UUID supersedes,
        String suffix,
        Instant occurredAt
    ) {
        return command(
            supersedes,
            suffix,
            occurredAt,
            ReviewerSentiment.DISLIKE,
            "Название обещает лёгкий перекус, но содержание тяжёлое."
        );
    }

    private static CreateReviewFeedbackCommand command(
        UUID supersedes,
        String suffix,
        Instant occurredAt,
        ReviewerSentiment sentiment,
        String reviewerComment
    ) {
        return new CreateReviewFeedbackCommand(
            UUID.randomUUID(),
            PROJECT_ID,
            sentiment,
            "Лёгкий перекус 🍔",
            "Бургеры и хот-доги к вечеру.",
            reviewerComment,
            "Бургеры к вечеру",
            null,
            "reviewer-id",
            "Ревьювер",
            "pushes_for_review_28_08.xlsx",
            LocalDate.parse("2026-08-28"),
            2,
            sourceSha(suffix),
            java.math.BigDecimal.ZERO,
            supersedes,
            List.of(new EvaluatorLink(CODE, VERSION_ID)),
            suffix.repeat(64),
            requestHash(suffix),
            occurredAt
        );
    }

    private static String sourceSha(String suffix) {
        return switch (suffix) {
            case "1" -> "a".repeat(64);
            case "2" -> "b".repeat(64);
            case "3" -> "c".repeat(64);
            default -> "9".repeat(64);
        };
    }

    private static String requestHash(String suffix) {
        return switch (suffix) {
            case "1" -> "d".repeat(64);
            case "2" -> "e".repeat(64);
            case "3" -> "f".repeat(64);
            default -> "8".repeat(64);
        };
    }

    private static void apply(Connection connection, String resource)
        throws Exception {
        try (InputStream input = PostgresPushEvaluatorReviewFeedbackRepositoryTest
            .class.getResourceAsStream("/db/migration/" + resource)) {
            if (input == null) throw new IllegalStateException(resource);
            try (Statement statement = connection.createStatement()) {
                statement.execute(new String(
                    input.readAllBytes(),
                    StandardCharsets.UTF_8
                ));
            }
        }
    }

    private static Connection jdbc() throws SQLException {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(),
            POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
    }

    private static int queryInt(String sql) throws SQLException {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement();
             var result = statement.executeQuery(sql)) {
            result.next();
            return result.getInt(1);
        }
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
