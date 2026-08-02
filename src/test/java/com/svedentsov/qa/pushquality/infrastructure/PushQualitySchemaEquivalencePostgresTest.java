package com.svedentsov.qa.pushquality.infrastructure;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PushQualitySchemaEquivalencePostgresTest {

    private static final String PGVECTOR_IMAGE =
            "pgvector/pgvector:pg16@sha256:"
                    + "1d533553fefe4f12e5d80c7b80622ba0c382abb5758856f"
                    + "52983d8789179f0fb";
    private static final String FRESH_DATABASE = "push_quality_fresh";
    private static final String UPGRADED_DATABASE = "push_quality_upgraded";
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(
                    DockerImageName.parse(PGVECTOR_IMAGE)
                            .asCompatibleSubstituteFor("postgres")
            )
                    .withDatabaseName("push_quality_migration_topology")
                    .withUsername("qa")
                    .withPassword("qa");

    private static List<String> freshSchema;
    private static List<String> upgradedSchema;
    private static List<String> freshRuntimePrivileges;
    private static List<String> upgradedRuntimePrivileges;
    private static int freshMigrationCount;
    private static int upgradedMigrationCount;
    private static Integer freshV490Checksum;
    private static Integer upgradedV490Checksum;

    @BeforeAll
    static void migrateBothSupportedPaths() throws SQLException {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("CREATE DATABASE " + FRESH_DATABASE);
            statement.execute("CREATE DATABASE " + UPGRADED_DATABASE);
        }

        Flyway fresh = flyway(FRESH_DATABASE, null);
        freshMigrationCount =
                PushQualityMigrationTestSupport.migrateAllPending(fresh);
        fresh.validate();
        PushQualityMigrationTestSupport.assertRepeatIsNoOp(fresh);

        try (Connection connection = connection(UPGRADED_DATABASE);
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE test_case_projects (
                        id UUID PRIMARY KEY,
                        name VARCHAR(255) NOT NULL,
                        created_by VARCHAR(255) NOT NULL
                    )
                    """);
            PushQualityMigrationPostgresTest.createAuditBaseline(statement);
            PushQualityMigrationTestSupport
                    .createChatSourceBindingBaseline(statement);
        }
        Flyway upgraded = flyway(UPGRADED_DATABASE, "466");
        upgraded.baseline();
        upgradedMigrationCount =
                PushQualityMigrationTestSupport.migrateAllPending(upgraded);
        upgraded.validate();
        PushQualityMigrationTestSupport.assertRepeatIsNoOp(upgraded);

        freshSchema = schemaSignature(FRESH_DATABASE);
        upgradedSchema = schemaSignature(UPGRADED_DATABASE);
        freshRuntimePrivileges = runtimePrivileges(FRESH_DATABASE);
        upgradedRuntimePrivileges = runtimePrivileges(UPGRADED_DATABASE);
        freshV490Checksum = migrationChecksum(FRESH_DATABASE, "490");
        upgradedV490Checksum = migrationChecksum(UPGRADED_DATABASE, "490");
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void freshAndSupportedModularPathsProduceEquivalentPushSchema() {
        assertThat(freshMigrationCount).isPositive();
        assertThat(upgradedMigrationCount).isPositive();
        assertThat(freshSchema)
                .as("V1-to-head and supported V466-to-head Push schemas")
                .isNotEmpty()
                .containsExactlyElementsOf(upgradedSchema);
    }

    @Test
    void bothPathsApplyTheSamePublishedV490Checksum() {
        assertThat(freshV490Checksum).isNotNull();
        assertThat(upgradedV490Checksum).isEqualTo(freshV490Checksum);
    }

    @Test
    void freshAndSupportedModularPathsProduceEquivalentRuntimeAcl() {
        assertThat(freshRuntimePrivileges)
                .as("qa_runtime Push table privileges")
                .containsExactlyElementsOf(upgradedRuntimePrivileges);
    }

    private static Flyway flyway(String database, String baselineVersion) {
        var configuration = Flyway.configure()
                .dataSource(
                        jdbcUrl(database),
                        POSTGRES.getUsername(),
                        POSTGRES.getPassword()
                )
                .locations("classpath:db/migration")
                .outOfOrder(true)
                .validateOnMigrate(false);
        if (baselineVersion != null) {
            configuration.baselineVersion(baselineVersion);
        }
        return configuration.load();
    }

    private static List<String> schemaSignature(String database)
            throws SQLException {
        List<String> signature = new ArrayList<>();
        try (Connection connection = connection(database);
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                     SELECT signature
                       FROM (
                         SELECT concat_ws('|',
                                    'relation', c.relname, c.relkind::text)
                                    AS signature
                           FROM pg_class c
                           JOIN pg_namespace n ON n.oid = c.relnamespace
                          WHERE n.nspname = 'public'
                            AND c.relname LIKE 'push\\_%' ESCAPE '\\'
                            AND c.relkind IN ('r', 'p', 'v', 'm', 'S')
                         UNION ALL
                         SELECT concat_ws('|',
                                    'column', table_name,
                                    lpad(ordinal_position::text, 4, '0'),
                                    column_name, data_type, udt_name,
                                    is_nullable, coalesce(column_default, ''))
                           FROM information_schema.columns
                          WHERE table_schema = 'public'
                            AND table_name LIKE 'push\\_%' ESCAPE '\\'
                         UNION ALL
                         SELECT concat_ws('|',
                                    'constraint', relation.relname,
                                    constraint_row.conname,
                                    constraint_row.contype::text,
                                    pg_get_constraintdef(
                                        constraint_row.oid, true
                                    ))
                           FROM pg_constraint constraint_row
                           JOIN pg_class relation
                             ON relation.oid = constraint_row.conrelid
                           JOIN pg_namespace namespace
                             ON namespace.oid = relation.relnamespace
                          WHERE namespace.nspname = 'public'
                            AND relation.relname LIKE 'push\\_%' ESCAPE '\\'
                         UNION ALL
                         SELECT concat_ws('|',
                                    'index', tablename, indexname, indexdef)
                           FROM pg_indexes
                          WHERE schemaname = 'public'
                            AND tablename LIKE 'push\\_%' ESCAPE '\\'
                         UNION ALL
                         SELECT concat_ws('|',
                                    'trigger', relation.relname,
                                    trigger_row.tgname,
                                    pg_get_triggerdef(trigger_row.oid, true))
                           FROM pg_trigger trigger_row
                           JOIN pg_class relation
                             ON relation.oid = trigger_row.tgrelid
                           JOIN pg_namespace namespace
                             ON namespace.oid = relation.relnamespace
                          WHERE namespace.nspname = 'public'
                            AND relation.relname LIKE 'push\\_%' ESCAPE '\\'
                            AND NOT trigger_row.tgisinternal
                       ) schema_objects
                      ORDER BY signature
                     """)) {
            while (rows.next()) {
                signature.add(normalize(rows.getString(1)));
            }
        }
        return List.copyOf(signature);
    }

    private static List<String> runtimePrivileges(String database)
            throws SQLException {
        List<String> privileges = new ArrayList<>();
        try (Connection connection = connection(database);
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                     SELECT signature
                       FROM (
                         SELECT concat_ws('|',
                                    'table', table_name,
                                    privilege_type, is_grantable) AS signature
                           FROM information_schema.role_table_grants
                          WHERE table_schema = 'public'
                            AND table_name LIKE 'push\\_%' ESCAPE '\\'
                            AND grantee = 'qa_runtime'
                         UNION ALL
                         SELECT concat_ws('|',
                                    'column', table_name, column_name,
                                    privilege_type, is_grantable) AS signature
                           FROM information_schema.column_privileges
                          WHERE table_schema = 'public'
                            AND table_name LIKE 'push\\_%' ESCAPE '\\'
                            AND grantee = 'qa_runtime'
                       ) runtime_acl
                      ORDER BY signature
                     """)) {
            while (rows.next()) {
                privileges.add(rows.getString(1));
            }
        }
        return List.copyOf(privileges);
    }

    private static Integer migrationChecksum(String database, String version)
            throws SQLException {
        try (Connection connection = connection(database);
             var statement = connection.prepareStatement("""
                     SELECT checksum
                       FROM flyway_schema_history
                      WHERE version = ?
                        AND success
                     """)) {
            statement.setString(1, version);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getObject(1, Integer.class);
            }
        }
    }

    private static Connection connection(String database)
            throws SQLException {
        return DriverManager.getConnection(
                jdbcUrl(database),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        );
    }

    private static String jdbcUrl(String database) {
        return "jdbc:postgresql://" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/" + database;
    }

    private static String normalize(String value) {
        return value.replaceAll("\\s+", " ").trim();
    }
}
