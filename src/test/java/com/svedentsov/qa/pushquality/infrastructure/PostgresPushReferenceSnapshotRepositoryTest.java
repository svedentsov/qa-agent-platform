package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .BoundReferenceSnapshot;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .BrandGuide;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .PublishReferenceSnapshotCommand;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .ReferenceSnapshot;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .ReferenceSnapshotPayload;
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
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PostgresPushReferenceSnapshotRepositoryTest {

    private static final UUID PROJECT_ID = id("01");
    private static final Instant NOW =
            Instant.parse("2026-07-30T08:00:00Z");
    private static final ObjectMapper OBJECT_MAPPER =
            new ObjectMapper().findAndRegisterModules();

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("push_reference_repository")
                    .withUsername("qa")
                    .withPassword("qa");

    private static PostgresPushReferenceSnapshotRepository repository;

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
                    INSERT INTO test_case_projects(id)
                    VALUES ('%s')
                    """.formatted(PROJECT_ID));
            statement.execute("""
                    CREATE OR REPLACE FUNCTION
                        reject_pushquality_append_only_mutation()
                    RETURNS trigger
                    LANGUAGE plpgsql
                    AS $$
                    BEGIN
                        RAISE EXCEPTION
                            'push quality record is append-only'
                            USING ERRCODE = '23514';
                    END
                    $$
                    """);
            apply(
                    connection,
                    "V494__Create_push_reference_snapshots.sql"
            );
            statement.execute("""
                    CREATE TABLE push_evaluation_runs (
                        id UUID PRIMARY KEY,
                        project_id UUID NOT NULL
                            REFERENCES test_case_projects(id),
                        input_snapshot_json JSONB,
                        started_at TIMESTAMPTZ,
                        deleted_at TIMESTAMPTZ
                    )
                    """);
            statement.execute("""
                    CREATE VIEW push_quality_product_runs_v1
                    WITH (security_invoker = true)
                    AS
                    SELECT run.*
                      FROM push_evaluation_runs run
                     WHERE run.deleted_at IS NULL
                    """);
        }

        ConnectionFactory connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                        + POSTGRES.getPassword() + "@"
                        + POSTGRES.getHost() + ":"
                        + POSTGRES.getMappedPort(5432) + "/"
                        + POSTGRES.getDatabaseName()
        );
        repository = new PostgresPushReferenceSnapshotRepository(
                org.springframework.r2dbc.core.DatabaseClient.create(
                        connectionFactory
                ),
                OBJECT_MAPPER
        );
    }

    @BeforeEach
    void clearData() throws SQLException {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    TRUNCATE TABLE
                        push_evaluation_runs,
                        push_reference_snapshots
                    """);
        }
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void concurrentDistinctPublicationsReceiveMonotonicVersions() {
        List<ReferenceSnapshot> results = Flux.range(0, 16)
                .flatMap(index -> repository.publish(
                        command(
                                UUID.nameUUIDFromBytes(
                                        ("snapshot-" + index).getBytes(
                                                StandardCharsets.UTF_8
                                        )
                                ),
                                "Справочник " + index,
                                payload(index)
                        )
                ), 16)
                .collectList()
                .block();

        assertThat(results).hasSize(16);
        assertThat(results)
                .extracting(ReferenceSnapshot::version)
                .containsExactlyInAnyOrderElementsOf(
                        IntStream.rangeClosed(1, 16)
                                .boxed()
                                .toList()
                );
        assertThat(repository.list(PROJECT_ID).collectList().block())
                .extracting(value -> value.version())
                .containsExactlyElementsOf(
                        IntStream.iterate(16, value -> value - 1)
                                .limit(16)
                                .boxed()
                                .toList()
                );
    }

    @Test
    void concurrentSameFingerprintPublicationIsIdempotent() {
        ReferenceSnapshotPayload payload = payload(1);
        List<ReferenceSnapshot> results = Flux.merge(
                repository.publish(command(
                        id("11"),
                        "Первый запрос",
                        payload
                )),
                repository.publish(command(
                        id("12"),
                        "Повторный запрос",
                        payload
                ))
        ).collectList().block();

        assertThat(results).hasSize(2);
        assertThat(results)
                .extracting(ReferenceSnapshot::id)
                .containsOnly(results.getFirst().id());
        assertThat(results)
                .extracting(ReferenceSnapshot::version)
                .containsOnly(1);
        assertThat(count("""
                SELECT count(*)
                  FROM push_reference_snapshots
                 WHERE project_id = '%s'
                """.formatted(PROJECT_ID))).isEqualTo(1);
    }

    @Test
    void resolvesOnlyTheExactSnapshotPinnedByTheRun() throws Exception {
        ReferenceSnapshot snapshot = repository.publish(command(
                id("21"),
                "Боевой справочник",
                payload(2)
        )).block();
        assertThat(snapshot).isNotNull();

        UUID exactRunId = id("31");
        UUID tamperedHashRunId = id("32");
        UUID tamperedVersionRunId = id("33");
        insertRun(
                exactRunId,
                snapshot.id(),
                snapshot.version(),
                snapshot.payloadHash()
        );
        insertRun(
                tamperedHashRunId,
                snapshot.id(),
                snapshot.version(),
                "f".repeat(64)
        );
        insertRun(
                tamperedVersionRunId,
                snapshot.id(),
                snapshot.version() + 1,
                snapshot.payloadHash()
        );

        BoundReferenceSnapshot bound = repository.findBoundToRun(
                PROJECT_ID,
                exactRunId
        ).block();
        assertThat(bound).isNotNull();
        assertThat(bound.snapshot()).isEqualTo(snapshot);
        assertThat(bound.campaignType()).isEqualTo("PROMO");
        assertThat(bound.campaignContext())
                .isEqualTo("Летняя кампания");
        assertThat(bound.runStartedAt()).isEqualTo(NOW);
        assertThat(repository.findBoundToRun(
                PROJECT_ID,
                tamperedHashRunId
        ).block()).isNull();
        assertThat(repository.findBoundToRun(
                PROJECT_ID,
                tamperedVersionRunId
        ).block()).isNull();
    }

    @Test
    void publishedSnapshotCannotBeChangedOrDeleted() {
        ReferenceSnapshot snapshot = repository.publish(command(
                id("41"),
                "Неизменяемый справочник",
                payload(4)
        )).block();
        assertThat(snapshot).isNotNull();

        assertThatThrownBy(() -> execute("""
                UPDATE push_reference_snapshots
                   SET name = 'Подмена'
                 WHERE id = '%s'
                """.formatted(snapshot.id())))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> execute("""
                DELETE FROM push_reference_snapshots
                 WHERE id = '%s'
                """.formatted(snapshot.id())))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("append-only");
        assertThat(repository.find(
                PROJECT_ID,
                snapshot.id()
        ).block()).isEqualTo(snapshot);
    }

    private static PublishReferenceSnapshotCommand command(
            UUID snapshotId,
            String name,
            ReferenceSnapshotPayload payload
    ) {
        return new PublishReferenceSnapshotCommand(
                snapshotId,
                PROJECT_ID,
                name,
                "integration-test",
                NOW.minusSeconds(3_600),
                NOW.plusSeconds(3_600),
                payload,
                hash(json(payload)),
                NOW.minusSeconds(60)
        );
    }

    private static ReferenceSnapshotPayload payload(int index) {
        return new ReferenceSnapshotPayload(
                "push-reference-snapshot-v1",
                new BrandGuide(
                        "brand." + index,
                        "Бренд " + index,
                        "ru-RU",
                        List.of("Бренд " + index),
                        List.of("запрещено " + index),
                        List.of("FRIENDLY")
                ),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of()
        );
    }

    private static void insertRun(
            UUID runId,
            UUID snapshotId,
            int version,
            String payloadHash
    ) throws Exception {
        String inputSnapshotJson = OBJECT_MAPPER.writeValueAsString(
                Map.of(
                        "referenceSnapshotId", snapshotId.toString(),
                        "referenceSnapshotVersion", version,
                        "referenceSnapshotHash", payloadHash,
                        "campaignType", "PROMO",
                        "campaignContext", "Летняя кампания"
                )
        );
        try (Connection connection = jdbc();
             PreparedStatement statement = connection.prepareStatement("""
                     INSERT INTO push_evaluation_runs(
                         id,
                         project_id,
                         input_snapshot_json,
                         started_at
                     ) VALUES (?, ?, CAST(? AS jsonb), ?)
                     """)) {
            statement.setObject(1, runId);
            statement.setObject(2, PROJECT_ID);
            statement.setString(3, inputSnapshotJson);
            statement.setObject(
                    4,
                    OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC)
            );
            statement.executeUpdate();
        }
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
                     PostgresPushReferenceSnapshotRepositoryTest.class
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

    private static void execute(String sql) throws SQLException {
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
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

    private static String json(Object value) {
        try {
            return OBJECT_MAPPER.writeValueAsString(value);
        } catch (Exception error) {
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
                "91000000-0000-0000-0000-0000000000" + suffix
        );
    }
}
