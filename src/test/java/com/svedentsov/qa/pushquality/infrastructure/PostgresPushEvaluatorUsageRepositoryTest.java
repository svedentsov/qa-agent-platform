package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorUsagePort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts.UsageKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.RuleMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.*;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.EvaluatorVersionBinding;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ResolvedEvaluator;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.FORM_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PostgresPushEvaluatorUsageRepositoryTest {
    private static final String CODE = "CLARITY_CHECK";
    private static final UUID VERSION_A = UUID.randomUUID();
    private static final UUID VERSION_B = UUID.randomUUID();
    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("push_evaluator_usages").withUsername("qa").withPassword("qa");
    private static PostgresPushEvaluatorUsageRepository repository;

    @BeforeAll
    static void prepareDatabase() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("""
                CREATE TABLE push_evaluation_profile_families (
                    project_id UUID NOT NULL, id UUID NOT NULL, display_name TEXT NOT NULL,
                    PRIMARY KEY(project_id, id)
                );
                CREATE TABLE push_evaluation_profiles (
                    project_id UUID NOT NULL, id UUID NOT NULL, name TEXT NOT NULL,
                    version INTEGER NOT NULL, PRIMARY KEY(project_id, id)
                );
                CREATE TABLE push_evaluation_profile_version_bindings (
                    project_id UUID NOT NULL, profile_id UUID NOT NULL, profile_family_id UUID NOT NULL,
                    availability_status TEXT NOT NULL, profile_schema_version TEXT NOT NULL,
                    PRIMARY KEY(project_id, profile_id)
                );
                CREATE TABLE push_evaluation_profile_defaults (
                    project_id UUID NOT NULL, profile_id UUID NOT NULL, PRIMARY KEY(project_id)
                );
                CREATE TABLE push_evaluation_profile_drafts (
                    project_id UUID NOT NULL, id UUID NOT NULL, profile_family_id UUID NOT NULL,
                    status TEXT NOT NULL, revision BIGINT NOT NULL, form_schema_version TEXT NOT NULL,
                    form_json JSONB NOT NULL, PRIMARY KEY(project_id, id)
                );
                CREATE TABLE push_profile_publication_snapshots (
                    project_id UUID NOT NULL, profile_id UUID NOT NULL,
                    publication_snapshot_json JSONB NOT NULL, PRIMARY KEY(project_id, profile_id)
                );
                CREATE TABLE push_evaluator_profile_publications (
                    project_id UUID NOT NULL, profile_id UUID NOT NULL, profile_version BIGINT NOT NULL,
                    evaluator_bindings_json JSONB NOT NULL, runtime_configuration_json JSONB NOT NULL,
                    PRIMARY KEY(project_id, profile_id, profile_version)
                );
                """);
        }
        repository = new PostgresPushEvaluatorUsageRepository(DatabaseClient.create(ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":" + POSTGRES.getPassword()
                + "@" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + POSTGRES.getDatabaseName()
        )), MAPPER);
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void exactStandaloneBReplacesSnapshotAForSameProjectProfileAndVersion() throws Exception {
        Coordinates c = profile(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 41, "PUBLISHED");
        snapshot(c, VERSION_A);
        standalone(c.project(), c.profile(), c.family(), 41, VERSION_B);
        execute("INSERT INTO push_evaluation_profile_defaults VALUES (?, ?)", c.project(), c.profile());

        var rows = repository.load(c.project()).collectList().block();

        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.form()).isNull();
            assertThat(row.resolvedEvaluators()).isEmpty();
            assertThat(row.selections()).containsExactly(new EvaluatorSelection(CODE, VERSION_B));
            assertThat(row.executionBindings()).singleElement().satisfies(binding ->
                assertThat(binding.evaluatorVersion()).isEqualTo(9));
            assertThat(row.version()).isEqualTo(41);
            assertThat(row.defaultProfile()).isTrue();
            assertThat(row.kind()).isEqualTo(UsageKind.PUBLISHED);
        });
    }

    @Test
    void otherProjectProfileAndVersionCannotSuppressSnapshotOrBecomeDefault() throws Exception {
        UUID project = UUID.randomUUID();
        Coordinates c = profile(project, UUID.randomUUID(), UUID.randomUUID(), 41, "PUBLISHED");
        snapshot(c, VERSION_A);
        execute("INSERT INTO push_evaluation_profile_defaults VALUES (?, ?)", c.project(), c.profile());
        standalone(project, c.profile(), c.family(), 40, VERSION_B);
        Coordinates other = profile(project, UUID.randomUUID(), UUID.randomUUID(), 55, "PUBLISHED");
        standalone(project, other.profile(), other.family(), 55, VERSION_B);
        Coordinates foreign = profile(UUID.randomUUID(), c.profile(), c.family(), 41, "PUBLISHED");
        standalone(foreign.project(), foreign.profile(), foreign.family(), 41, VERSION_B);

        var rows = repository.load(project).collectList().block();
        assertThat(rows).hasSize(3);
        var exactProfile = rows.stream().filter(row -> row.profileId().equals(c.profile())).toList();
        assertThat(exactProfile).hasSize(2);
        assertThat(exactProfile.stream().filter(row -> row.version() == 41)).singleElement().satisfies(row -> {
            assertThat(row.resolvedEvaluators()).hasSize(1);
            assertThat(row.selections()).containsExactly(new EvaluatorSelection(CODE, VERSION_A));
            assertThat(row.defaultProfile()).isTrue();
        });
        assertThat(exactProfile.stream().filter(row -> row.version() == 40)).singleElement().satisfies(row -> {
            assertThat(row.executionBindings()).hasSize(1);
            assertThat(row.defaultProfile()).isFalse();
            assertThat(row.kind()).isEqualTo(UsageKind.HISTORICAL);
        });
    }

    @Test
    void standalonePublicationNeedsNeitherOldSnapshotNorProfileVersionBinding() throws Exception {
        UUID project = UUID.randomUUID();
        UUID profile = UUID.randomUUID();
        UUID family = UUID.randomUUID();
        execute("INSERT INTO push_evaluation_profile_families VALUES (?, ?, ?)", project, family, "Independent family");
        execute("INSERT INTO push_evaluation_profiles VALUES (?, ?, ?, ?)", project, profile, "Standalone profile", 77);
        standalone(project, profile, family, 77, VERSION_B);

        assertThat(repository.load(project).collectList().block()).singleElement().satisfies(row -> {
            assertThat(row.profileFamilyId()).isEqualTo(family);
            assertThat(row.profileId()).isEqualTo(profile);
            assertThat(row.version()).isEqualTo(77);
            assertThat(row.profileName()).isEqualTo("Standalone profile");
            assertThat(row.kind()).isEqualTo(UsageKind.PUBLISHED);
            assertThat(row.form()).isNull();
            assertThat(row.selections()).containsExactly(new EvaluatorSelection(CODE, VERSION_B));
        });
    }

    @Test
    void activeDraftPreservesRevisionAndExcludesPublishedDraftState() throws Exception {
        UUID project = UUID.randomUUID();
        UUID family = UUID.randomUUID();
        execute("INSERT INTO push_evaluation_profile_families VALUES (?, ?, ?)", project, family, "Draft family");
        UUID draft = UUID.randomUUID();
        draft(project, family, draft, "DRAFT", 12);
        draft(project, family, UUID.randomUUID(), "PUBLISHED", 13);

        assertThat(repository.load(project).collectList().block()).singleElement().satisfies(row -> {
            assertThat(row.draftId()).isEqualTo(draft);
            assertThat(row.profileId()).isNull();
            assertThat(row.draftRevision()).isEqualTo(12);
            assertThat(row.version()).isNull();
            assertThat(row.defaultProfile()).isFalse();
            assertThat(row.kind()).isEqualTo(UsageKind.ACTIVE_DRAFT);
            assertThat(row.selections()).containsExactly(new EvaluatorSelection(CODE, VERSION_A));
        });
    }

    @Test
    void historicalSnapshotAndFamilyRootedStandaloneRetainTheirOwnCoordinates() throws Exception {
        UUID project = UUID.randomUUID();
        Coordinates historical = profile(project, UUID.randomUUID(), UUID.randomUUID(), 20, "ARCHIVED");
        snapshot(historical, VERSION_A);
        Coordinates current = profile(project, UUID.randomUUID(), UUID.randomUUID(), 21, "PUBLISHED");
        standalone(project, current.family(), current.family(), 21, VERSION_B);
        execute("INSERT INTO push_evaluation_profile_defaults VALUES (?, ?)", project, current.profile());

        var rows = repository.load(project).collectList().block();
        assertThat(rows).hasSize(2);
        assertThat(rows.stream().filter(row -> row.profileId().equals(historical.profile()))).singleElement()
            .satisfies(row -> assertThat(row.kind()).isEqualTo(UsageKind.HISTORICAL));
        assertThat(rows.stream().filter(row -> row.profileId().equals(current.family()))).singleElement()
            .satisfies(row -> {
                assertThat(row.profileFamilyId()).isEqualTo(current.family());
                assertThat(row.version()).isEqualTo(21);
                assertThat(row.kind()).isEqualTo(UsageKind.PUBLISHED);
                assertThat(row.defaultProfile()).isTrue();
            });
    }

    @Test
    void realQuerySentinelRejectsOverflowRatherThanReturningPartialProjection() throws Exception {
        UUID project = UUID.randomUUID();
        UUID family = UUID.randomUUID();
        execute("INSERT INTO push_evaluation_profile_families VALUES (?, ?, ?)", project, family, "Large test family");
        execute("""
            INSERT INTO push_evaluation_profile_drafts
            SELECT ?, gen_random_uuid(), ?, 'DRAFT', 1, ?, ?::jsonb FROM generate_series(1, ?)
            """, project, family, FORM_SCHEMA_VERSION, MAPPER.writeValueAsString(form(VERSION_A)),
            PushEvaluatorUsagePort.MAX_DOCUMENTS + 1);
        assertThatThrownBy(() -> repository.load(project).collectList().block())
            .isInstanceOf(PushEvaluatorUsagePort.ProjectionLimitExceeded.class);
    }

    private static Coordinates profile(UUID project, UUID profile, UUID family, int ordinal, String status) throws Exception {
        execute("INSERT INTO push_evaluation_profile_families VALUES (?, ?, ?)", project, family, "Family");
        execute("INSERT INTO push_evaluation_profiles VALUES (?, ?, ?, ?)", project, profile, "Profile", ordinal);
        execute("INSERT INTO push_evaluation_profile_version_bindings VALUES (?, ?, ?, ?, ?)",
            project, profile, family, status, PROFILE_SCHEMA_VERSION);
        return new Coordinates(project, profile, family, ordinal);
    }

    private static void snapshot(Coordinates c, UUID version) throws Exception {
        var resolved = new ResolvedEvaluator(CODE, "policy-v1", "d".repeat(64), "CONTENT_QUALITY",
            List.of(RuleMechanism.DETERMINISTIC), StrictnessCode.REVIEW, "result-v1", "implementation-v1",
            new EvaluatorVersionBinding(version, 3, null, null));
        execute("INSERT INTO push_profile_publication_snapshots VALUES (?, ?, ?::jsonb)", c.project(), c.profile(),
            MAPPER.writeValueAsString(Map.of("form", form(version), "resolvedEvaluators", List.of(resolved),
                "snapshotFingerprint", "f".repeat(64))));
    }

    private static void standalone(UUID project, UUID profile, UUID family, long ordinal, UUID version) throws Exception {
        var binding = new EvaluatorBinding(CODE, "CONTENT_QUALITY", SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            version, 9, "b".repeat(64), (String) null, null, RuntimeConfiguration.DEFAULT_DETERMINISTIC);
        execute("INSERT INTO push_evaluator_profile_publications VALUES (?, ?, ?, ?::jsonb, ?::jsonb)",
            project, profile, ordinal, MAPPER.writeValueAsString(List.of(binding)),
            MAPPER.writeValueAsString(Map.of("profileFamilyId", family, "profileConfigFingerprint", "c".repeat(64))));
    }

    private static void draft(UUID project, UUID family, UUID draft, String status, long revision) throws Exception {
        execute("INSERT INTO push_evaluation_profile_drafts VALUES (?, ?, ?, ?, ?, ?, ?::jsonb)",
            project, draft, family, status, revision, FORM_SCHEMA_VERSION, MAPPER.writeValueAsString(form(VERSION_A)));
    }

    private static ConfigurableProfileForm form(UUID version) {
        return new ConfigurableProfileForm(PROFILE_SCHEMA_VERSION, "Profile", "Description",
            ConfigurablePresetCode.RECOMMENDED, List.of(new EvaluatorSelection(CODE, version)));
    }

    private static void execute(String sql, Object... args) throws Exception {
        try (Connection connection = jdbc(); PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < args.length; index++) {
                statement.setObject(index + 1, args[index]);
            }
            statement.execute();
        }
    }

    private static Connection jdbc() throws Exception {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private record Coordinates(UUID project, UUID profile, UUID family, int ordinal) { }
}
