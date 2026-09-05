package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ModelBindingMode;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.*;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.*;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.*;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
    .ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
    .EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
    .DraftStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
    .ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
    .ValidationState;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.*;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.*;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Signal;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;

import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.HARD_GATE_POLICY_VERSION;
import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.DECISION_POLICY_SCHEMA_VERSION;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.FORMULA_SCHEMA_VERSION;

import static com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.RUNTIME_CONFIGURATION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
    .MODEL_BINDING_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("push-quality-postgres")
class PostgresPushProfileExactSuccessorPublicationTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "72000000-0000-0000-0000-000000000001"
    );
    private static final UUID FAMILY_ID = UUID.fromString(
        "72000000-0000-0000-0000-000000000002"
    );
    private static final UUID SOURCE_PROFILE_ID = UUID.fromString(
        "72000000-0000-0000-0000-000000000003"
    );
    private static final UUID DRAFT_ID = UUID.fromString(
        "72000000-0000-0000-0000-000000000004"
    );
    private static final UUID SOURCE_EVALUATOR_VERSION_ID = UUID.fromString(
        "72000000-0000-0000-0000-000000000005"
    );
    private static final UUID CURRENT_EVALUATOR_VERSION_ID = UUID.fromString(
        "72000000-0000-0000-0000-000000000006"
    );
    private static final String EVALUATOR_CODE = "TOV_EXAMPLE";
    private static final Instant NOW = Instant.parse(
        "2026-08-29T18:00:00Z"
    );
    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_exact_profile_successor")
            .withUsername("qa")
            .withPassword("qa");

    private static ObjectMapper mapper;
    private static PushProfilePublicationCompiler compiler;
    private static DatabaseClient database;
    private static R2dbcTransactionManager transactionManager;
    private static PostgresPushProfilePublicationCommandRepository
        commandRepository;
    private static PostgresPushProfilePublicationReadRepository
        readRepository;
    private static PostgresPushEvaluatorProfileDefaultRepository
        evaluatorDefaultRepository;
    private static PostgresPushEvaluatorProfilePublicationRepository
        evaluatorPublicationRepository;
    private static PublicationSnapshot sourceSnapshot;
    private static PublicationSnapshot targetSnapshot;

    @BeforeAll
    static void createSchema() throws Exception {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute(schema());
        }
        ConnectionFactory connectionFactory = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost()
                + ":" + POSTGRES.getMappedPort(5432) + "/"
                + POSTGRES.getDatabaseName()
        );
        mapper = new ObjectMapper().findAndRegisterModules();
        compiler = new PushProfilePublicationCompiler(
            mapper,
            new PushProfileDraftValidator(mapper)
        );
        database = DatabaseClient.create(connectionFactory);
        transactionManager = new R2dbcTransactionManager(connectionFactory);
        commandRepository = new PostgresPushProfilePublicationCommandRepository(
            database,
            mapper,
            compiler,
            transactionManager
        );
        readRepository = new PostgresPushProfilePublicationReadRepository(
            database,
            mapper,
            compiler
        );
        evaluatorDefaultRepository =
            new PostgresPushEvaluatorProfileDefaultRepository(database);
        evaluatorPublicationRepository =
            new PostgresPushEvaluatorProfilePublicationRepository(
                database,
                mapper
            );
        sourceSnapshot = snapshot(SOURCE_EVALUATOR_VERSION_ID, 1);
        targetSnapshot = snapshot(CURRENT_EVALUATOR_VERSION_ID, 2);
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @BeforeEach
    void seed() throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("""
                TRUNCATE push_evaluation_profile_events,
                         push_evaluation_profile_commands,
                         push_evaluation_profile_defaults,
                         push_evaluator_profile_default_events,
                         push_evaluator_profile_publications,
                         push_profile_publication_snapshots,
                         push_evaluation_profile_version_bindings,
                         push_evaluation_profile_drafts,
                         push_evaluation_profiles,
                         push_evaluation_profile_families,
                         push_evaluator_template_versions,
                         push_evaluator_template_definitions
                """);
        }
        insert("""
            INSERT INTO push_evaluation_profile_families (
                id, project_id, stable_key, display_name, description,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                :id, :projectId, 'default', 'Default', '',
                'tester', :now, 'tester', :now
            )
            """, Map.of("id", FAMILY_ID, "projectId", PROJECT_ID,
            "now", NOW.atOffset(ZoneOffset.UTC)));
        insert("""
            INSERT INTO push_evaluator_template_definitions (
                evaluator_code, lifecycle_state, current_version_id
            ) VALUES (:code, 'ACTIVE', :currentVersionId)
            """, Map.of("code", EVALUATOR_CODE,
            "currentVersionId", CURRENT_EVALUATOR_VERSION_ID));
        insert("""
            INSERT INTO push_evaluator_template_versions (
                id, evaluator_code, version_number
            ) VALUES (:id, :code, 2)
            """, Map.of("id", CURRENT_EVALUATOR_VERSION_ID,
            "code", EVALUATOR_CODE));
        insert("""
            INSERT INTO push_evaluation_profiles (
                id, project_id, name, version, status,
                profile_schema_version, platform_profile, brand_policy,
                rules_json, thresholds_json, model_capability_profile,
                config_fingerprint, created_by, created_at, updated_at
            ) VALUES (
                :id, :projectId, 'Default', 31, 'PUBLISHED',
                :schema, '{}'::jsonb, '{}'::jsonb, '{}'::jsonb,
                '{}'::jsonb, '{}'::jsonb, :fingerprint,
                'tester', :now, :now
            )
            """, Map.of(
            "id", SOURCE_PROFILE_ID,
            "projectId", PROJECT_ID,
            "schema", PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION,
            "fingerprint", sourceSnapshot.snapshotFingerprint(),
            "now", NOW.atOffset(ZoneOffset.UTC)
        ));
        insert("""
            INSERT INTO push_evaluation_profile_version_bindings (
                profile_id, project_id, profile_family_id,
                availability_status, profile_schema_version, published_at
            ) VALUES (
                :profileId, :projectId, :familyId,
                'PUBLISHED', :schema, :now
            )
            """, Map.of(
            "profileId", SOURCE_PROFILE_ID,
            "projectId", PROJECT_ID,
            "familyId", FAMILY_ID,
            "schema", PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION,
            "now", NOW.atOffset(ZoneOffset.UTC)
        ));
        insertSnapshot(SOURCE_PROFILE_ID, sourceSnapshot);
        insert("""
            INSERT INTO push_evaluation_profile_defaults (
                project_id, profile_family_id, profile_id, set_by, set_at
            ) VALUES (
                :projectId, :familyId, :profileId, 'tester', :now
            )
            """, Map.of(
            "projectId", PROJECT_ID,
            "familyId", FAMILY_ID,
            "profileId", SOURCE_PROFILE_ID,
            "now", NOW.atOffset(ZoneOffset.UTC)
        ));
        insert("""
            INSERT INTO push_evaluation_profile_drafts (
                id, project_id, profile_family_id, status,
                form_schema_version, form_json, revision,
                validation_state, config_fingerprint,
                updated_by, updated_at
            ) VALUES (
                :id, :projectId, :familyId, 'DRAFT',
                :schema, :form, 7, 'VALID', :fingerprint,
                'tester', :now
            )
            """, Map.of(
            "id", DRAFT_ID,
            "projectId", PROJECT_ID,
            "familyId", FAMILY_ID,
            "schema", PushProfileCatalogContracts.FORM_SCHEMA_VERSION,
            "form", Json.of(mapper.writeValueAsString(
                targetSnapshot.form()
            )),
            "fingerprint", targetSnapshot.formFingerprint(),
            "now", NOW.atOffset(ZoneOffset.UTC)
        ));
    }

    @Test
    void publishesTheExactSuccessorAndDefaultAtomicallyAndReplays() {
        PublishExactSuccessorCommand command = command(catalogDigest());

        var created = commandRepository
            .publishExactSuccessorAndMakeDefault(command)
            .block();
        UUID evaluatorPublicationId = UUID.fromString(
            "72000000-0000-0000-0000-000000000088"
        );
        var selected = evaluatorDefaultRepository.appendIfChanged(
            PROJECT_ID,
            evaluatorPublicationId,
            "tester",
            NOW
        ).block();
        var replayed = commandRepository
            .publishExactSuccessorAndMakeDefault(command)
            .block();
        var replaySelection = evaluatorDefaultRepository.appendIfChanged(
            PROJECT_ID,
            evaluatorPublicationId,
            "tester",
            NOW.plusSeconds(1)
        ).block();

        assertThat(created).isNotNull();
        assertThat(created.version()).isEqualTo(32);
        assertThat(created.defaultProfile()).isTrue();
        assertThat(replayed.profileId()).isEqualTo(created.profileId());
        assertThat(replaySelection.id()).isEqualTo(selected.id());
        assertThat(count("push_evaluation_profiles")).isEqualTo(2);
        assertThat(count("push_evaluation_profile_commands")).isEqualTo(1);
        assertThat(count("push_evaluation_profile_events")).isEqualTo(2);
        assertThat(count("push_evaluator_profile_default_events"))
            .isEqualTo(1);
        assertThat(scalar("""
            SELECT profile_id::text
              FROM push_evaluation_profile_defaults
             WHERE project_id = '%s'
            """.formatted(PROJECT_ID))).isEqualTo(
            created.profileId().toString()
        );
        assertThat(scalar("""
            SELECT status || ':' || revision
              FROM push_evaluation_profile_drafts
             WHERE id = '%s'
            """.formatted(DRAFT_ID))).isEqualTo("PUBLISHED:8");
    }

    @Test
    void concurrentPublishCannotCreateTwoSuccessorsForOneDraft() {
        List<ExpectedEvaluatorHead> expectedHeads = List.of(
            new ExpectedEvaluatorHead(
                EVALUATOR_CODE,
                CURRENT_EVALUATOR_VERSION_ID,
                "stored-evaluator-version-2"
            )
        );
        PublishExactSuccessorCommand first = command(
            catalogDigest(),
            targetSnapshot,
            expectedHeads,
            "a".repeat(64),
            "b".repeat(64)
        );
        PublishExactSuccessorCommand second = command(
            catalogDigest(),
            targetSnapshot,
            expectedHeads,
            "c".repeat(64),
            "d".repeat(64)
        );

        List<Signal<ProfileVersion>> outcomes = Flux.merge(
            Mono.defer(() -> commandRepository
                .publishExactSuccessorAndMakeDefault(first).materialize()),
            Mono.defer(() -> commandRepository
                .publishExactSuccessorAndMakeDefault(second).materialize())
        ).collectList().block();
        List<ProfileVersion> created = outcomes.stream()
            .filter(Signal::isOnNext)
            .map(Signal::get)
            .toList();
        List<Throwable> rejected = outcomes.stream()
            .filter(Signal::isOnError)
            .map(Signal::getThrowable)
            .toList();

        assertThat(created).hasSize(1);
        assertThat(rejected).hasSize(1);
        assertThat(rejected.get(0)).isInstanceOf(PushQualityFailure.class);
        assertThat(count("push_evaluation_profiles")).isEqualTo(2);
        assertThat(count("push_evaluation_profile_commands")).isEqualTo(1);
        assertThat(count("push_evaluation_profile_events")).isEqualTo(2);
        assertThat(count("push_evaluation_profile_version_bindings"))
            .isEqualTo(2);
        assertThat(count("push_evaluation_profile_defaults")).isEqualTo(1);
    }

    @Test
    void ordinaryPublicationAcceptsExactPublishedPolicy() {
        var command = new com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.PublishProfileCommand(
            PROJECT_ID, DRAFT_ID, 7, targetSnapshot, "a".repeat(64), "b".repeat(64), "tester", NOW
        );
        assertThat(commandRepository.publish(command).block().version()).isEqualTo(32);
    }

    @Test
    void exactSuccessorPreservesPolicyAcrossReplayConflictAndRollback()
        throws Exception {
        ScoreDecisionPolicy policy = numericPolicy("0.75");
        PublicationSnapshot numericSource = numericSnapshot(
            SOURCE_EVALUATOR_VERSION_ID,
            1,
            policy
        );
        PublicationSnapshot numericTarget = numericSnapshot(
            CURRENT_EVALUATOR_VERSION_ID,
            2,
            policy
        );
        replaceSeededSourceAndDraft(numericSource, numericTarget);
        PublishExactSuccessorCommand command = numericCommand(
            numericSource,
            numericTarget,
            "4".repeat(64)
        );

        var created = commandRepository
            .publishExactSuccessorAndMakeDefault(command)
            .block();
        var replayed = commandRepository
            .publishExactSuccessorAndMakeDefault(command)
            .block();
        String expectedDigest = numericTarget.score()
            .decisionPolicy().policyDigest();

        assertThat(replayed.profileId()).isEqualTo(created.profileId());
        assertThat(scalar("""
            SELECT publication_snapshot_json #>>
                       '{score,decisionPolicy,policyDigest}'
              FROM push_profile_publication_snapshots
             WHERE project_id = '%s'
               AND profile_id = '%s'
            """.formatted(PROJECT_ID, created.profileId())))
            .isEqualTo(expectedDigest);

        PublicationSnapshot changedTarget = numericSnapshot(
            CURRENT_EVALUATOR_VERSION_ID,
            2,
            numericPolicy("0.74")
        );
        assertThatThrownBy(() -> commandRepository
            .publishExactSuccessorAndMakeDefault(numericCommand(
                numericSource,
                changedTarget,
                "5".repeat(64)
            ))
            .block())
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("IDEMPOTENCY_KEY_REUSED");

        commandRepository.makeDefault(new VersionCommand(
            PROJECT_ID,
            FAMILY_ID,
            31,
            null,
            "6".repeat(64),
            "7".repeat(64),
            "tester",
            NOW.plusSeconds(2)
        )).block();
        assertThat(scalar("""
            SELECT profile_id::text
              FROM push_evaluation_profile_defaults
             WHERE project_id = '%s'
            """.formatted(PROJECT_ID)))
            .isEqualTo(SOURCE_PROFILE_ID.toString());
        PublicationSnapshot rolledBack = readRepository.findSnapshot(
            PROJECT_ID,
            SOURCE_PROFILE_ID
        ).block();
        assertThat(rolledBack.score().decisionPolicy().policyDigest())
            .isEqualTo(numericSource.score()
                .decisionPolicy().policyDigest());
        assertThat(rolledBack.snapshotFingerprint())
            .isEqualTo(numericSource.snapshotFingerprint());

        commandRepository.makeDefault(new VersionCommand(
            PROJECT_ID,
            FAMILY_ID,
            32,
            null,
            "8".repeat(64),
            "9".repeat(64),
            "tester",
            NOW.plusSeconds(3)
        )).block();
        assertThat(scalar("""
            SELECT profile_id::text
              FROM push_evaluation_profile_defaults
             WHERE project_id = '%s'
            """.formatted(PROJECT_ID)))
            .isEqualTo(created.profileId().toString());
    }

    @Test
    void catalogDriftRollsBackEveryPublicationMutation() {
        PublishExactSuccessorCommand drifted = command("f".repeat(64));

        assertThatThrownBy(() -> commandRepository
            .publishExactSuccessorAndMakeDefault(drifted)
            .block())
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PROFILE_EXACT_SUCCESSOR_CATALOG_DRIFT");

        assertThat(count("push_evaluation_profiles")).isEqualTo(1);
        assertThat(count("push_evaluation_profile_commands")).isZero();
        assertThat(count("push_evaluation_profile_events")).isZero();
        assertThat(scalar("""
            SELECT profile_id::text
              FROM push_evaluation_profile_defaults
             WHERE project_id = '%s'
            """.formatted(PROJECT_ID))).isEqualTo(
            SOURCE_PROFILE_ID.toString()
        );
        assertThat(scalar("""
            SELECT status || ':' || revision
              FROM push_evaluation_profile_drafts
             WHERE id = '%s'
            """.formatted(DRAFT_ID))).isEqualTo("DRAFT:7");
    }

    @Test
    void alteredHeadsCannotReplayTheSameIdempotencyIdentity() {
        PublishExactSuccessorCommand command = command(catalogDigest());
        var created = commandRepository
            .publishExactSuccessorAndMakeDefault(command)
            .block();
        PublishExactSuccessorCommand alteredHeads = command(
            catalogDigest(),
            List.of(new ExpectedEvaluatorHead(
                EVALUATOR_CODE,
                CURRENT_EVALUATOR_VERSION_ID,
                "stored-evaluator-version-999"
            )),
            "3".repeat(64)
        );

        assertThatThrownBy(() -> commandRepository
            .publishExactSuccessorAndMakeDefault(alteredHeads)
            .block())
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("IDEMPOTENCY_KEY_REUSED");

        assertThat(created).isNotNull();
        assertThat(count("push_evaluation_profiles")).isEqualTo(2);
        assertThat(count("push_evaluation_profile_commands")).isEqualTo(1);
        assertThat(count("push_evaluation_profile_events")).isEqualTo(2);
    }

    @Test
    void sourceDefaultDriftRollsBackEveryPublicationMutation() {
        UUID driftedProfileId = UUID.fromString(
            "72000000-0000-0000-0000-000000000099"
        );
        insert("""
            UPDATE push_evaluation_profile_defaults
               SET profile_id = :profileId
             WHERE project_id = :projectId
            """, Map.of(
            "profileId", driftedProfileId,
            "projectId", PROJECT_ID
        ));

        assertThatThrownBy(() -> commandRepository
            .publishExactSuccessorAndMakeDefault(command(catalogDigest()))
            .block())
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PROFILE_EXACT_SUCCESSOR_SOURCE_DRIFT");

        assertThat(count("push_evaluation_profiles")).isEqualTo(1);
        assertThat(count("push_evaluation_profile_commands")).isZero();
        assertThat(count("push_evaluation_profile_events")).isZero();
        assertThat(scalar("""
            SELECT status || ':' || revision
              FROM push_evaluation_profile_drafts
             WHERE id = '%s'
            """.formatted(DRAFT_ID))).isEqualTo("DRAFT:7");
    }

    @Test
    void nonVersionTargetFormDriftRollsBackEveryPublicationMutation()
        throws Exception {
        PublicationSnapshot renamedTarget = snapshot(
            CURRENT_EVALUATOR_VERSION_ID,
            2,
            "Renamed by an untrusted caller"
        );
        insert("""
            UPDATE push_evaluation_profile_drafts
               SET form_json = :form,
                   config_fingerprint = :fingerprint
             WHERE id = :draftId
            """, Map.of(
            "form", Json.of(mapper.writeValueAsString(
                renamedTarget.form()
            )),
            "fingerprint", renamedTarget.formFingerprint(),
            "draftId", DRAFT_ID
        ));

        assertThatThrownBy(() -> commandRepository
            .publishExactSuccessorAndMakeDefault(command(
                catalogDigest(),
                renamedTarget
            ))
            .block())
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PROFILE_EXACT_SUCCESSOR_TARGET_FORM_DRIFT");

        assertThat(count("push_evaluation_profiles")).isEqualTo(1);
        assertThat(count("push_evaluation_profile_commands")).isZero();
        assertThat(count("push_evaluation_profile_events")).isZero();
        assertThat(scalar("""
            SELECT status || ':' || revision
              FROM push_evaluation_profile_drafts
             WHERE id = '%s'
            """.formatted(DRAFT_ID))).isEqualTo("DRAFT:7");
    }

    @Test
    void laterFamilyVersionPreventsReplayWithoutAdditionalMutation()
        throws Exception {
        PublishExactSuccessorCommand command = command(catalogDigest());
        var created = commandRepository
            .publishExactSuccessorAndMakeDefault(command)
            .block();
        UUID laterProfileId = UUID.fromString(
            "72000000-0000-0000-0000-000000000089"
        );
        insert("""
            INSERT INTO push_evaluation_profiles (
                id, project_id, name, version, status,
                profile_schema_version, platform_profile, brand_policy,
                rules_json, thresholds_json, model_capability_profile,
                config_fingerprint, created_by, created_at, updated_at
            ) VALUES (
                :id, :projectId, 'Later', 33, 'PUBLISHED',
                :schema, '{}'::jsonb, '{}'::jsonb, '{}'::jsonb,
                '{}'::jsonb, '{}'::jsonb, :fingerprint,
                'tester', :now, :now
            )
            """, Map.of(
            "id", laterProfileId,
            "projectId", PROJECT_ID,
            "schema", PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION,
            "fingerprint", targetSnapshot.snapshotFingerprint(),
            "now", NOW.plusSeconds(2).atOffset(ZoneOffset.UTC)
        ));
        insert("""
            INSERT INTO push_evaluation_profile_version_bindings (
                profile_id, project_id, profile_family_id,
                availability_status, profile_schema_version, published_at
            ) VALUES (
                :profileId, :projectId, :familyId,
                'PUBLISHED', :schema, :now
            )
            """, Map.of(
            "profileId", laterProfileId,
            "projectId", PROJECT_ID,
            "familyId", FAMILY_ID,
            "schema", PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION,
            "now", NOW.plusSeconds(2).atOffset(ZoneOffset.UTC)
        ));
        insertSnapshot(laterProfileId, targetSnapshot);

        assertThatThrownBy(() -> commandRepository
            .publishExactSuccessorAndMakeDefault(command)
            .block())
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PROFILE_EXACT_SUCCESSOR_REPLAY_WINDOW_DRIFT");

        assertThat(created).isNotNull();
        assertThat(count("push_evaluation_profiles")).isEqualTo(3);
        assertThat(count("push_evaluation_profile_commands")).isEqualTo(1);
        assertThat(count("push_evaluation_profile_events")).isEqualTo(2);
    }

    @Test
    void transactionalServiceReplayKeepsEverySidecarIdempotent() {
        PushEvaluatorProfilePublicationService evaluatorPublications =
            successfulEvaluatorPublications();
        PushProfilePublicationLifecycleService service = transactionalService(
            evaluatorPublications
        );

        var created = executeExact(service, "service-replay-key");
        StoredPublication firstPublication = evaluatorPublicationRepository
            .find(PROJECT_ID, created.profileId(), 32)
            .block();
        var replayed = executeExact(service, "service-replay-key");
        StoredPublication replayPublication = evaluatorPublicationRepository
            .find(PROJECT_ID, created.profileId(), 32)
            .block();

        assertThat(replayed.profileId()).isEqualTo(created.profileId());
        assertThat(replayPublication.id()).isEqualTo(firstPublication.id());
        assertThat(replayPublication.publication().bindings())
            .containsExactlyElementsOf(
                firstPublication.publication().bindings()
            );
        assertThat(count("push_evaluation_profiles")).isEqualTo(2);
        assertThat(count("push_evaluation_profile_commands")).isEqualTo(1);
        assertThat(count("push_evaluation_profile_events")).isEqualTo(2);
        assertThat(count("push_evaluator_profile_publications")).isEqualTo(1);
        assertThat(count("push_evaluator_profile_default_events"))
            .isEqualTo(1);
    }

    @Test
    void transactionalServiceRollsBackWhenEvaluatorSidecarFails() {
        PushEvaluatorProfilePublicationService evaluatorPublications = mock(
            PushEvaluatorProfilePublicationService.class
        );
        when(evaluatorPublications.publishBindings(
            eq(PROJECT_ID),
            org.mockito.ArgumentMatchers.any(UUID.class),
            eq(32L),
            anyList()
        )).thenReturn(Mono.error(new IllegalStateException(
            "synthetic evaluator sidecar failure"
        )));
        PushProfilePublicationLifecycleService service = transactionalService(
            evaluatorPublications
        );

        assertThatThrownBy(() -> executeExact(
            service,
            "service-rollback-key"
        )).isInstanceOf(PushQualityFailure.class)
            .hasMessage(
                "PROFILE_GLOBAL_EVALUATOR_PUBLICATION_INVALID"
            );

        assertThat(count("push_evaluation_profiles")).isEqualTo(1);
        assertThat(count("push_evaluation_profile_commands")).isZero();
        assertThat(count("push_evaluation_profile_events")).isZero();
        assertThat(count("push_evaluator_profile_publications")).isZero();
        assertThat(count("push_evaluator_profile_default_events")).isZero();
        assertThat(scalar("""
            SELECT status || ':' || revision
              FROM push_evaluation_profile_drafts
             WHERE id = '%s'
            """.formatted(DRAFT_ID))).isEqualTo("DRAFT:7");
        assertThat(scalar("""
            SELECT profile_id::text
              FROM push_evaluation_profile_defaults
             WHERE project_id = '%s'
            """.formatted(PROJECT_ID))).isEqualTo(
            SOURCE_PROFILE_ID.toString()
        );
    }

    private static PushProfilePublicationLifecycleService
    transactionalService(
        PushEvaluatorProfilePublicationService evaluatorPublications
    ) {
        PushProjectScopeAuthorizer authorizer = mock(
            PushProjectScopeAuthorizer.class
        );
        PushPermissionPort permissions = mock(
            PushPermissionPort.class
        );
        PushProfileDraftPort drafts = mock(PushProfileDraftPort.class);
        PushEvaluatorVersionBindingResolver evaluatorVersions = mock(
            PushEvaluatorVersionBindingResolver.class
        );
        ProfileDraft draft = targetDraft();
        Map<String, EvaluatorVersionBinding> bindings = Map.of(
            EVALUATOR_CODE,
            evaluatorVersionBinding()
        );
        when(authorizer.requireProjectAccess(PROJECT_ID)).thenReturn(
            Mono.just(identity())
        );
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(drafts.findDraft(PROJECT_ID, DRAFT_ID)).thenReturn(
            Mono.just(draft)
        );
        when(evaluatorVersions.resolve(PROJECT_ID, draft, "user-id"))
            .thenReturn(Mono.just(bindings));
        PushEvaluatorProfileDefaultService evaluatorDefaults =
            new PushEvaluatorProfileDefaultService(
                authorizer,
                permissions,
                evaluatorPublicationRepository,
                evaluatorDefaultRepository,
                Clock.fixed(NOW, ZoneOffset.UTC)
            );
        PushProfilePublicationLifecycleService target =
            new PushProfilePublicationLifecycleService(
                authorizer,
                permissions,
                drafts,
                readRepository,
                commandRepository,
                compiler,
                evaluatorVersions,
                evaluatorPublications,
                evaluatorDefaults,
                Clock.fixed(NOW, ZoneOffset.UTC)
            );
        TransactionInterceptor transactions = new TransactionInterceptor(
            transactionManager,
            new AnnotationTransactionAttributeSource()
        );
        ProxyFactory factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvice(transactions);
        return (PushProfilePublicationLifecycleService) factory.getProxy();
    }

    private static PushEvaluatorProfilePublicationService
    successfulEvaluatorPublications() {
        PushEvaluatorProfilePublicationService service = mock(
            PushEvaluatorProfilePublicationService.class
        );
        when(service.publishBindings(
            eq(PROJECT_ID),
            org.mockito.ArgumentMatchers.any(UUID.class),
            eq(32L),
            anyList()
        )).thenAnswer(invocation -> {
            UUID profileId = invocation.getArgument(1);
            long version = invocation.getArgument(2);
            return evaluatorPublicationRepository.append(
                evaluatorPublication(profileId, version),
                "user-id"
            );
        });
        return service;
    }

    private static com.svedentsov.qa.pushquality.domain
        .PushEvaluatorProfileContracts.Publication evaluatorPublication(
        UUID profileId,
        long version
    ) {
        EvaluatorBinding binding = new EvaluatorBinding(
            EVALUATOR_CODE,
            "STYLE",
            CONFIGURABLE_EVALUATOR_EXECUTE,
            CURRENT_EVALUATOR_VERSION_ID,
            2,
            "d".repeat(64),
            "evaluator-version:" + CURRENT_EVALUATOR_VERSION_ID + ":2",
            "d".repeat(64),
            PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
        );
        List<EvaluatorBinding> bindings = List.of(binding);
        RuntimeConfiguration runtime = new RuntimeConfiguration(
            RUNTIME_CONFIGURATION_VERSION,
            FAMILY_ID,
            PushEvaluationProfileSchemaCatalog.CURRENT,
            targetSnapshot.snapshotFingerprint(),
            "DECISION",
            null,
            EvaluatorPromptLineage.materialized(
                bindings,
                "c".repeat(64)
            )
        );
        return new PushEvaluatorProfilePublicationCompiler()
            .compileBindings(
                PROJECT_ID,
                profileId,
                version,
                bindings,
                runtime,
                NOW
            );
    }

    private static com.svedentsov.qa.pushquality.domain
        .PushProfilePublicationContracts.ProfileVersion executeExact(
        PushProfilePublicationLifecycleService service,
        String idempotencyKey
    ) {
        return service.publishExactSuccessorAndMakeDefault(
            PROJECT_ID,
            DRAFT_ID,
            "\"push-profile-draft-v1-7\"",
            idempotencyKey,
            SOURCE_PROFILE_ID,
            31,
            sourceSnapshot.formFingerprint(),
            true,
            32,
            1,
            catalogDigest(),
            List.of(new PushProfilePublicationLifecycleService
                .ExpectedEvaluatorHeadInput(
                EVALUATOR_CODE,
                CURRENT_EVALUATOR_VERSION_ID,
                "stored-evaluator-version-2"
            ))
        ).block();
    }

    private static ProfileDraft targetDraft() {
        return new ProfileDraft(
            DRAFT_ID,
            PROJECT_ID,
            FAMILY_ID,
            null,
            null,
            DraftStatus.DRAFT,
            7,
            targetSnapshot.form(),
            ValidationState.VALID,
            List.of(),
            targetSnapshot.formFingerprint(),
            "tester",
            NOW.minusSeconds(60),
            "tester",
            NOW
        );
    }

    private static EvaluatorVersionBinding evaluatorVersionBinding() {
        return new EvaluatorVersionBinding(
            CURRENT_EVALUATOR_VERSION_ID,
            2,
            "d".repeat(64),
            new ModelBinding(
                ModelBindingMode.PROJECT_DEFAULT,
                null,
                MODEL_BINDING_VERSION
            ),
            "STYLE",
            2L
        );
    }

    private static com.svedentsov.qa.pushquality.application.port.identity.PushActor identity() {
        return new com.svedentsov.qa.pushquality.application.port.identity.PushActor("user-id", java.util.Optional.ofNullable("user@example.test"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED);
    }

    private static PublishExactSuccessorCommand command(
        String catalogDigest
    ) {
        return command(catalogDigest, targetSnapshot);
    }

    private static PublishExactSuccessorCommand command(
        String catalogDigest,
        PublicationSnapshot snapshot
    ) {
        return command(
            catalogDigest,
            snapshot,
            List.of(new ExpectedEvaluatorHead(
                EVALUATOR_CODE,
                CURRENT_EVALUATOR_VERSION_ID,
                "stored-evaluator-version-2"
            )),
            "2".repeat(64)
        );
    }

    private static PublishExactSuccessorCommand command(
        String catalogDigest,
        List<ExpectedEvaluatorHead> expectedHeads,
        String requestFingerprint
    ) {
        return command(
            catalogDigest,
            targetSnapshot,
            expectedHeads,
            requestFingerprint
        );
    }

    private static PublishExactSuccessorCommand command(
        String catalogDigest,
        PublicationSnapshot snapshot,
        List<ExpectedEvaluatorHead> expectedHeads,
        String requestFingerprint
    ) {
        return command(
            catalogDigest,
            snapshot,
            expectedHeads,
            "1".repeat(64),
            requestFingerprint
        );
    }

    private static PublishExactSuccessorCommand command(
        String catalogDigest,
        PublicationSnapshot snapshot,
        List<ExpectedEvaluatorHead> expectedHeads,
        String idempotencyKeyHash,
        String requestFingerprint
    ) {
        return new PublishExactSuccessorCommand(
            PROJECT_ID,
            DRAFT_ID,
            7,
            snapshot,
            SOURCE_PROFILE_ID,
            31,
            sourceSnapshot.formFingerprint(),
            true,
            32,
            1,
            catalogDigest,
            expectedHeads,
            idempotencyKeyHash,
            requestFingerprint,
            "tester",
            NOW
        );
    }

    private static PublicationSnapshot snapshot(
        UUID evaluatorVersionId,
        int evaluatorVersion
    ) {
        return snapshot(evaluatorVersionId, evaluatorVersion, "Default");
    }

    private static PublicationSnapshot snapshot(
        UUID evaluatorVersionId,
        int evaluatorVersion,
        String name
    ) {
        ConfigurableProfileForm preset = PushProfileCatalogContracts
            .recommendedPreset();
        ConfigurableProfileForm form = new ConfigurableProfileForm(
            preset.schemaVersion(),
            name,
            "",
            preset.preset(),
            List.of(new EvaluatorSelection(
                EVALUATOR_CODE,
                evaluatorVersionId,
                Map.of(), Map.of(), true
            ))
        );
        PushProfileDraftValidator validator = new PushProfileDraftValidator(
            mapper
        );
        ProfileDraft draft = new ProfileDraft(
            DRAFT_ID,
            PROJECT_ID,
            FAMILY_ID,
            null,
            null,
            DraftStatus.DRAFT,
            7,
            form,
            ValidationState.VALID,
            List.of(),
            validator.fingerprint(form),
            "tester",
            NOW.minusSeconds(60),
            "tester",
            NOW
        );
        return compiler.compile(
            draft,
            Map.of(EVALUATOR_CODE, new EvaluatorVersionBinding(
                evaluatorVersionId,
                evaluatorVersion,
                "d".repeat(64),
                new ModelBinding(
                    ModelBindingMode.PROJECT_DEFAULT,
                    null,
                    MODEL_BINDING_VERSION
                ),
                "STYLE",
                (long) evaluatorVersion
            ))
        );
    }

    private static PublicationSnapshot numericSnapshot(
        UUID evaluatorVersionId,
        int evaluatorVersion,
        ScoreDecisionPolicy policy
    ) {
        ConfigurableProfileForm preset = PushProfileCatalogContracts
            .recommendedPreset();
        ScoreFormulaDefinition formula = new ScoreFormulaDefinition(
            FORMULA_SCHEMA_VERSION,
            Reducer.WEIGHTED_MEAN,
            List.of(new ScoreGroup("QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE, true, true)),
            List.of(new EvaluatorWeight(
                EVALUATOR_CODE,
                evaluatorVersionId,
                "QUALITY",
                100,
                EvaluatorAggregation.AVERAGE,
                true,
                true
            )),
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            BigDecimal.ONE,
            List.of(new DisplayBand(
                "ALL",
                "All",
                BigDecimal.ZERO,
                BigDecimal.ONE,
                "quality-all"
            )),
            new RoundingPolicy(DisplayRoundingMode.HALF_UP, 1),
            List.of()
        );
        ConfigurableProfileForm form = new ConfigurableProfileForm(
            preset.schemaVersion(),
            preset.name(),
            preset.description(),
            preset.preset(),
            List.of(new EvaluatorSelection(
                EVALUATOR_CODE,
                evaluatorVersionId,
                Map.of(), Map.of(), true
            )),
            formula,
            policy
        );
        PushProfileDraftValidator validator = new PushProfileDraftValidator(
            mapper
        );
        ProfileDraft draft = new ProfileDraft(
            DRAFT_ID,
            PROJECT_ID,
            FAMILY_ID,
            null,
            null,
            DraftStatus.DRAFT,
            7,
            form,
            ValidationState.VALID,
            List.of(),
            validator.fingerprint(form),
            "tester",
            NOW.minusSeconds(60),
            "tester",
            NOW
        );
        return compiler.compile(
            draft,
            Map.of(EVALUATOR_CODE, new EvaluatorVersionBinding(
                evaluatorVersionId,
                evaluatorVersion,
                "d".repeat(64),
                new ModelBinding(
                    ModelBindingMode.PROJECT_DEFAULT,
                    null,
                    MODEL_BINDING_VERSION
                ),
                "STYLE",
                (long) evaluatorVersion
            ))
        );
    }

    private static ScoreDecisionPolicy numericPolicy(String floor) {
        return new ScoreDecisionPolicy(
            DECISION_POLICY_SCHEMA_VERSION,
            List.of(
                new RowVerdictBand(
                    ScoreDecisionVerdict.REVIEW,
                    BigDecimal.ZERO,
                    new BigDecimal("0.65"),
                    null
                ),
                new RowVerdictBand(
                    ScoreDecisionVerdict.WARN,
                    new BigDecimal("0.65"),
                    new BigDecimal("0.80"),
                    null
                ),
                new RowVerdictBand(
                    ScoreDecisionVerdict.PASS,
                    new BigDecimal("0.80"),
                    null,
                    BigDecimal.ONE
                )
            ),
            List.of(new ScoreFloorRule(
                ScoreFloorScope.EVALUATOR,
                List.of(EVALUATOR_CODE),
                new BigDecimal(floor),
                ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                ReviewAction.REVIEW,
                false,
                false
            )),
            ReviewAction.REVIEW,
            new BatchDecisionPolicy(
                true,
                com.svedentsov.qa.pushquality.domain
                    .PushEvaluationAggregationContracts.Verdict.REVIEW,
                com.svedentsov.qa.pushquality.domain
                    .PushEvaluationAggregationContracts.Verdict.REVIEW,
                BigDecimal.ZERO,
                com.svedentsov.qa.pushquality.domain
                    .PushEvaluationAggregationContracts.Verdict.REVIEW
            ),
            HARD_GATE_POLICY_VERSION,
            List.of()
        );
    }

    private static void replaceSeededSourceAndDraft(
        PublicationSnapshot numericSource,
        PublicationSnapshot numericTarget
    ) throws Exception {
        insert("""
            UPDATE push_evaluation_profiles
               SET config_fingerprint = :fingerprint
             WHERE project_id = :projectId
               AND id = :profileId
            """, Map.of(
            "fingerprint", numericSource.snapshotFingerprint(),
            "projectId", PROJECT_ID,
            "profileId", SOURCE_PROFILE_ID
        ));
        insert("""
            DELETE FROM push_profile_publication_snapshots
             WHERE project_id = :projectId
               AND profile_id = :profileId
            """, Map.of(
            "projectId", PROJECT_ID,
            "profileId", SOURCE_PROFILE_ID
        ));
        insertSnapshot(SOURCE_PROFILE_ID, numericSource);
        insert("""
            UPDATE push_evaluation_profile_drafts
               SET form_json = :form,
                   config_fingerprint = :fingerprint
             WHERE project_id = :projectId
               AND id = :draftId
            """, Map.of(
            "form", Json.of(mapper.writeValueAsString(
                numericTarget.form()
            )),
            "fingerprint", numericTarget.formFingerprint(),
            "projectId", PROJECT_ID,
            "draftId", DRAFT_ID
        ));
    }

    private static PublishExactSuccessorCommand numericCommand(
        PublicationSnapshot numericSource,
        PublicationSnapshot numericTarget,
        String requestFingerprint
    ) {
        return new PublishExactSuccessorCommand(
            PROJECT_ID,
            DRAFT_ID,
            7,
            numericTarget,
            SOURCE_PROFILE_ID,
            31,
            numericSource.formFingerprint(),
            true,
            32,
            1,
            catalogDigest(),
            List.of(new ExpectedEvaluatorHead(
                EVALUATOR_CODE,
                CURRENT_EVALUATOR_VERSION_ID,
                "stored-evaluator-version-2"
            )),
            "1".repeat(64),
            requestFingerprint,
            "tester",
            NOW
        );
    }

    private static String catalogDigest() {
        try {
            Map<String, Object> head = new LinkedHashMap<>();
            head.put("evaluatorCode", EVALUATOR_CODE);
            head.put(
                "evaluatorVersionId",
                CURRENT_EVALUATOR_VERSION_ID.toString()
            );
            head.put("policyVersion", "stored-evaluator-version-2");
            return HexFormat.of().formatHex(MessageDigest
                .getInstance("SHA-256")
                .digest(mapper.writeValueAsString(List.of(head))
                    .getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static void insertSnapshot(
        UUID profileId,
        PublicationSnapshot snapshot
    ) throws Exception {
        insert("""
            INSERT INTO push_profile_publication_snapshots (
                project_id, profile_id, profile_family_id,
                snapshot_version, form_schema_version,
                profile_schema_version, form_fingerprint,
                snapshot_fingerprint, policy_version, policy_digest,
                rule_catalog_digest, score_definition_version,
                score_definition_digest, publication_snapshot_json,
                created_by, created_at
            ) VALUES (
                :projectId, :profileId, :familyId,
                :snapshotVersion, :formSchemaVersion,
                :profileSchemaVersion, :formFingerprint,
                :snapshotFingerprint, :policyVersion, :policyDigest,
                :ruleCatalogDigest, :scoreDefinitionVersion,
                :scoreDefinitionDigest, :snapshot, 'tester', :now
            )
            """, Map.ofEntries(
            Map.entry("projectId", PROJECT_ID),
            Map.entry("profileId", profileId),
            Map.entry("familyId", FAMILY_ID),
            Map.entry("snapshotVersion", snapshot.snapshotVersion()),
            Map.entry("formSchemaVersion", snapshot.formSchemaVersion()),
            Map.entry("profileSchemaVersion", snapshot.profileSchemaVersion()),
            Map.entry("formFingerprint", snapshot.formFingerprint()),
            Map.entry("snapshotFingerprint", snapshot.snapshotFingerprint()),
            Map.entry("policyVersion", snapshot.policy().policyVersion()),
            Map.entry("policyDigest", snapshot.policy().policyDigest()),
            Map.entry("ruleCatalogDigest", snapshot.policy().ruleCatalogDigest()),
            Map.entry("scoreDefinitionVersion", snapshot.score().definitionVersion()),
            Map.entry("scoreDefinitionDigest", snapshot.score().definitionDigest()),
            Map.entry("snapshot", Json.of(mapper.writeValueAsString(snapshot))),
            Map.entry("now", NOW.atOffset(ZoneOffset.UTC))
        ));
    }

    private static void insert(String sql, Map<String, Object> bindings) {
        DatabaseClient.GenericExecuteSpec statement = database.sql(sql);
        for (Map.Entry<String, Object> entry : bindings.entrySet()) {
            statement = statement.bind(entry.getKey(), entry.getValue());
        }
        statement.fetch().rowsUpdated().block();
    }

    private static long count(String table) {
        return Long.parseLong(scalar("SELECT count(*)::text FROM " + table));
    }

    private static String scalar(String sql) {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getString(1);
        } catch (SQLException error) {
            throw new IllegalStateException(error);
        }
    }

    private static String schema() {
        return """
            CREATE TABLE push_evaluation_profile_families (
                id UUID PRIMARY KEY, project_id UUID NOT NULL,
                stable_key TEXT NOT NULL, display_name TEXT NOT NULL,
                description TEXT NOT NULL, created_by TEXT NOT NULL,
                created_at TIMESTAMPTZ NOT NULL, updated_by TEXT NOT NULL,
                updated_at TIMESTAMPTZ NOT NULL,
                removed_by TEXT, removed_at TIMESTAMPTZ,
                CONSTRAINT chk_push_profile_families_removal
                    CHECK (
                        (removed_by IS NULL AND removed_at IS NULL)
                        OR
                        (removed_by IS NOT NULL AND removed_at IS NOT NULL)
                    )
            );
            CREATE TABLE push_evaluation_profiles (
                id UUID PRIMARY KEY, project_id UUID NOT NULL,
                name TEXT NOT NULL, version INTEGER NOT NULL,
                status TEXT NOT NULL, profile_schema_version TEXT NOT NULL,
                platform_profile JSONB NOT NULL, brand_policy JSONB NOT NULL,
                rules_json JSONB NOT NULL, thresholds_json JSONB NOT NULL,
                model_capability_profile JSONB NOT NULL,
                config_fingerprint TEXT NOT NULL, created_by TEXT NOT NULL,
                created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                UNIQUE (project_id, name, version)
            );
            CREATE TABLE push_evaluation_profile_version_bindings (
                profile_id UUID PRIMARY KEY, project_id UUID NOT NULL,
                profile_family_id UUID NOT NULL,
                availability_status TEXT NOT NULL,
                profile_schema_version TEXT NOT NULL,
                published_at TIMESTAMPTZ NOT NULL, retired_by TEXT,
                retired_at TIMESTAMPTZ, retirement_reason_code TEXT
            );
            CREATE TABLE push_evaluation_profile_drafts (
                id UUID PRIMARY KEY, project_id UUID NOT NULL,
                profile_family_id UUID NOT NULL, status TEXT NOT NULL,
                form_schema_version TEXT NOT NULL, form_json JSONB NOT NULL,
                revision BIGINT NOT NULL, validation_state TEXT NOT NULL,
                config_fingerprint TEXT, updated_by TEXT NOT NULL,
                updated_at TIMESTAMPTZ NOT NULL
            );
            CREATE TABLE push_profile_publication_snapshots (
                project_id UUID NOT NULL, profile_id UUID PRIMARY KEY,
                profile_family_id UUID NOT NULL, snapshot_version TEXT NOT NULL,
                form_schema_version TEXT NOT NULL,
                profile_schema_version TEXT NOT NULL,
                form_fingerprint TEXT NOT NULL,
                snapshot_fingerprint TEXT NOT NULL,
                policy_version TEXT NOT NULL, policy_digest TEXT NOT NULL,
                rule_catalog_digest TEXT NOT NULL,
                score_definition_version TEXT NOT NULL,
                score_definition_digest TEXT NOT NULL,
                publication_snapshot_json JSONB NOT NULL,
                created_by TEXT NOT NULL, created_at TIMESTAMPTZ NOT NULL
            );
            CREATE TABLE push_evaluation_profile_defaults (
                project_id UUID PRIMARY KEY, profile_family_id UUID NOT NULL,
                profile_id UUID NOT NULL, set_by TEXT NOT NULL,
                set_at TIMESTAMPTZ NOT NULL
            );
            CREATE TABLE push_evaluator_profile_default_events (
                id UUID PRIMARY KEY, project_id UUID NOT NULL,
                publication_id UUID NOT NULL, selected_by TEXT NOT NULL,
                selected_at TIMESTAMPTZ NOT NULL
            );
            CREATE TABLE push_evaluator_profile_publications (
                id UUID PRIMARY KEY, project_id UUID NOT NULL,
                profile_id UUID NOT NULL, profile_version BIGINT NOT NULL,
                publication_version TEXT NOT NULL,
                evaluator_bindings_json JSONB NOT NULL,
                execution_plan_digest TEXT NOT NULL,
                runtime_configuration_json JSONB,
                published_by TEXT NOT NULL,
                published_at TIMESTAMPTZ NOT NULL,
                UNIQUE (project_id, profile_id, profile_version)
            );
            CREATE TABLE push_evaluation_profile_events (
                id UUID PRIMARY KEY, project_id UUID NOT NULL,
                profile_family_id UUID, draft_id UUID, profile_id UUID,
                event_type TEXT NOT NULL, reason_code TEXT NOT NULL,
                actor_id TEXT NOT NULL, old_config_fingerprint TEXT,
                new_config_fingerprint TEXT, old_prompt_digest TEXT,
                new_prompt_digest TEXT, request_fingerprint TEXT,
                metadata_json JSONB NOT NULL, occurred_at TIMESTAMPTZ NOT NULL
            );
            CREATE TABLE push_evaluation_profile_commands (
                id UUID PRIMARY KEY, project_id UUID NOT NULL,
                operation TEXT NOT NULL, idempotency_key_hash TEXT NOT NULL,
                request_fingerprint TEXT NOT NULL, profile_family_id UUID,
                draft_id UUID, profile_id UUID, profile_version INTEGER,
                actor_id TEXT NOT NULL, completed_at TIMESTAMPTZ NOT NULL,
                UNIQUE (project_id, operation, idempotency_key_hash)
            );
            CREATE TABLE push_evaluator_template_definitions (
                evaluator_code TEXT PRIMARY KEY, lifecycle_state TEXT NOT NULL,
                current_version_id UUID
            );
            CREATE TABLE push_evaluator_template_versions (
                id UUID PRIMARY KEY, evaluator_code TEXT NOT NULL,
                version_number INTEGER NOT NULL
            );
            """;
    }
}
