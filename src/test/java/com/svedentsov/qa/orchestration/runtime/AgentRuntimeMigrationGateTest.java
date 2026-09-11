package com.svedentsov.qa.orchestration.runtime;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static com.svedentsov.qa.pushquality.infrastructure.PushQualityMigrationTestSupport.migrateAllPending;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Explicit, Docker-backed migration gate. The normal test task discovers this class but skips it;
 * {@code ./gradlew agentRuntimeMigrationGate} enables it and must reach a real pgvector PostgreSQL.
 */
@EnabledIfSystemProperty(named = AgentRuntimeMigrationGateTest.GATE_PROPERTY, matches = "true")
class AgentRuntimeMigrationGateTest {

    static final String GATE_PROPERTY = "qa.agent-runtime.migration-gate.enabled";

    private static final DockerImageName PGVECTOR_IMAGE = DockerImageName
            .parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres");

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(PGVECTOR_IMAGE)
            .withDatabaseName("qa_agent_runtime_migration_gate")
            .withUsername("qa")
            .withPassword("qa");

    private static final Pattern QUOTED_CHECK_VALUE = Pattern.compile("'([^']+)'");
    private static final UUID PRE_V331_SESSION_ID = UUID.fromString("56f57f61-a69e-4b61-9371-31b2cb74b3e5");

    @BeforeAll
    static void startPostgres() {
        // Deliberately no disabledWithoutDocker/assumption fallback: the explicit gate must fail
        // when Docker cannot be started instead of reporting a misleading successful skip.
        POSTGRES.start();
        provisionExternalRuntimeRole();
    }

    private static void provisionExternalRuntimeRole() {
        try (Connection connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        ); Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        } catch (SQLException exception) {
            throw new IllegalStateException(
                    "Could not provision the pre-Flyway qa_runtime role",
                    exception
            );
        }
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void migratesV1ThroughLatestAndEnforcesRuntimeAndSourceContracts() throws SQLException {
        Flyway preV331Flyway = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target("330")
                .load();

        MigrateResult initial = preV331Flyway.migrate();
        assertThat(initial.success).isTrue();
        assertThat(initial.migrationsExecuted)
                .as("a clean database must execute the pre-V331 migration history")
                .isPositive();

        seedPreV331Session();

        Flyway flyway = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .load();

        int upgradedMigrations = migrateAllPending(flyway);
        assertThat(upgradedMigrations)
                .as("an existing V330 database must execute every remaining migration")
                .isPositive();

        MigrateResult repeat = flyway.migrate();
        assertThat(repeat.success).isTrue();
        assertThat(repeat.migrationsExecuted)
                .as("a repeated Flyway migrate must be a zero-change operation")
                .isZero();

        try (Connection connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        )) {
            assertSuccessfulMigration(connection, "320", "Add runtime status to chat messages");
            assertSuccessfulMigration(connection, "321", "Create agent source registry");
            assertSuccessfulMigration(connection, "322", "Create agent source ingestion outbox");
            assertSuccessfulMigration(connection, "323", "Create agent source legacy origin lineage");
            assertSuccessfulMigration(connection, "324", "Protect file backed knowledge page ownership");
            assertSuccessfulMigration(connection, "325", "Create agent runtime evidence ledger");
            assertSuccessfulMigration(connection, "326", "Create agent source file upload receipts");
            assertSuccessfulMigration(connection, "327", "Create agent source ingestion worker receipts");
            assertSuccessfulMigration(connection, "328", "Create agent chat branches and binding guards");
            assertSuccessfulMigration(connection, "329", "Harden agent runtime citation chat lineage");
            assertSuccessfulMigration(connection, "330", "Persist signed background context packets");
            assertSuccessfulMigration(connection, "331", "Persist agent chat branch turn lineage");
            assertSuccessfulMigration(connection, "332", "Create agent runtime native transcript");
            assertSuccessfulMigration(connection, "333", "Expand agent runtime trajectory statuses");
            assertSuccessfulMigration(connection, "334", "Sanitize legacy agent workflow failures");
            assertSuccessfulMigration(connection, "335", "Cancel native runs for cancelled async tasks");
            assertSuccessfulMigration(connection, "336", "Sanitize legacy agent provider failures");
            assertSuccessfulMigration(connection, "337", "Preserve controlled stop async task outcome");
            assertSuccessfulMigration(connection, "338", "Allow rejected approval terminal outcome");
            assertSuccessfulMigration(connection, "339", "Repair terminal capability failure transcripts");
            assertSuccessfulMigration(connection, "340", "Preserve timeout async task outcome");
            assertSuccessfulMigration(connection, "341", "Fence agent runtime task leases");
            assertSuccessfulMigration(connection, "342", "Audit legacy orchestration integrity");
            assertSuccessfulMigration(connection, "343", "Create assistant event stream journal");
            assertSuccessfulMigration(connection, "344", "Create atomic agent turn commit outbox");
            assertSuccessfulMigration(connection, "345", "Create conversation projection outbox");
            assertSuccessfulMigration(connection, "346", "Create canonical turn journal");
            assertSuccessfulMigration(connection, "347", "Retain assistant stream projection safely");
            assertSuccessfulMigration(connection, "348", "Index durable queue reconciliation");
            assertSuccessfulMigration(connection, "349", "Make async delegations durable work");
            assertSuccessfulMigration(connection, "350", "Make post run reviews durable work");
            assertSuccessfulMigration(connection, "351", "Create runtime admission leases");
            assertSuccessfulMigration(connection, "352", "Create async delegation late result journal");
            assertSuccessfulMigration(connection, "353", "Create grounding boundary assessments");
            assertSuccessfulMigration(connection, "354", "Version source ingestion events");
            assertSuccessfulMigration(connection, "355", "Protect context packet consumption");
            assertSuccessfulMigration(connection, "356", "Derive post run review generations safely");
            assertSuccessfulMigration(connection, "357", "Create workspace scm snapshots");
            assertSuccessfulMigration(connection, "358", "Version workspace route definitions");
            assertSuccessfulMigration(connection, "359", "Create durable workspace execution");
            assertSuccessfulMigration(connection, "360", "Freeze post run evidence packages");
            assertSuccessfulMigration(connection, "362", "Create workspace verification state machines");
            assertSuccessfulMigration(connection, "363", "Create requirement to tests journey");
            assertSuccessfulMigration(connection, "364", "Create impact regression journey");
            assertSuccessfulMigration(connection, "365", "Create workspace merge readiness decisions");
            assertSuccessfulMigration(connection, "366", "Create run defect retest journey");
            assertSuccessfulMigration(connection, "367", "Create exploratory ui journey");
            assertSuccessfulMigration(connection, "368", "Create openapi rbac security journey");
            assertSuccessfulMigration(connection, "369", "Create test data journey");
            assertSuccessfulMigration(connection, "370", "Create release gate journey");
            assertSuccessfulMigration(connection, "371", "Create qa assistant journal");
            assertSuccessfulMigration(connection, "372", "Freeze agent learning evaluation proofs");
            assertSuccessfulMigration(connection, "373", "Create reviewed canary governance");
            assertSuccessfulMigration(connection, "375", "Bind qa assistant to workspace execution");
            assertSuccessfulMigration(connection, "376", "Create legacy retirement evidence");
            assertSuccessfulMigration(connection, "377", "Make reviewed canary operational");
            assertSuccessfulMigration(connection, "378", "Persist canary execution and recovery");
            assertSuccessfulMigration(connection, "379", "Bind j1 verified context and change set approval");
            assertSuccessfulMigration(connection, "380", "Operationalize j1 requirement to tests");
            assertSuccessfulMigration(connection, "381", "Allow chat deletion with execution history");
            assertSuccessfulMigration(connection, "384", "Harden impact regression json bindings");
            assertSuccessfulMigration(connection, "385", "Add exact j2 ci approval gate");
            assertSuccessfulMigration(connection, "386", "Correct durable workspace terminal outcome priority");
            assertSuccessfulMigration(connection, "387", "Create durable change set context capture");
            assertSuccessfulMigration(connection, "388", "Reserve j3 commands before external actions");
            assertSuccessfulMigration(connection, "389", "Separate trusted j2 ci receipts");
            assertSuccessfulMigration(connection, "390", "Create local j3 platform defect tracker");
            assertSuccessfulMigration(connection, "391", "Create local j4 browser receipts");
            assertSuccessfulMigration(connection, "392", "Operationalize j5 security execution");
            assertSuccessfulMigration(connection, "393", "Create j3 run context capture");
            assertSuccessfulMigration(connection, "394", "Create j4 exploration context capture");
            assertSuccessfulMigration(connection, "395", "Operationalize local j6 test data lifecycle");
            assertSuccessfulMigration(connection, "396", "Operationalize release gate journey");
            assertSuccessfulMigration(connection, "397", "Create j3 durable human pauses");
            assertSuccessfulMigration(connection, "398", "Create j4 durable finding review");
            assertSuccessfulMigration(connection, "399", "Create j6 test data context capture");
            assertSuccessfulMigration(connection, "400", "Unify workspace approval transition guard");
            assertSuccessfulMigration(connection, "401", "Operationalize j5 real security boundary");
            assertSuccessfulMigration(connection, "402", "Create j7 release context capture");
            assertSuccessfulMigration(connection, "403", "Externalize j6 encryption key");
            assertSuccessfulMigration(connection, "404", "Repair runtime hash framing");
            assertSuccessfulMigration(connection, "405", "Create j1 requirement context capture");
            assertSuccessfulMigration(connection, "406", "Create j5 security context capture");
            assertSuccessfulMigration(connection, "407", "Bind j7 selection to release context capture");
            assertSuccessfulMigration(connection, "408", "Bind j4 context to deployment proof");
            assertSuccessfulMigration(connection, "409", "Harden j4 deployment proof versions");
            assertSuccessfulMigration(connection, "410", "Fix canary rollback recovery claim");
            assertSuccessfulMigration(connection, "411", "Create iam schema");
            assertSuccessfulMigration(connection, "412", "Seed iam permission catalog and system roles");
            assertSuccessfulMigration(connection, "413", "Configure runtime database privileges");
            assertSuccessfulMigration(connection, "414", "Persist queued task authorization snapshot");
            assertSuccessfulMigration(connection, "415", "Create legacy identity mapping registry");
            assertSuccessfulMigration(connection, "416", "Create canonical audit foundation");
            assertSuccessfulMigration(connection, "417", "Seed audit permission catalog");
            assertSuccessfulMigration(connection, "418", "Harden audit retention operations");
            assertSuccessfulMigration(connection, "419", "Create secure audit export jobs");
            assertSuccessfulMigration(connection, "420", "Make audit export trail and cleanup crash safe");
            assertSuccessfulMigration(connection, "421", "Separate durable delegation child run coordinates");
            assertSuccessfulMigration(connection, "422", "Index audit related coordinates");
            assertSuccessfulMigration(connection, "423", "Create audit runtime completeness ledger");
            assertSuccessfulMigration(connection, "424", "Register audit export runtime expectations");
            assertSuccessfulMigration(connection, "425", "Register agent runtime expectations");
            assertSuccessfulMigration(connection, "426", "Register remaining runtime source receipts");
            assertSuccessfulMigration(connection, "427", "Project assistant failures to canonical audit");
            assertSuccessfulMigration(connection, "428", "Allow distinct file uploads with same name");
            assertSuccessfulMigration(connection, "429", "Trust proven owner source inheritance");
            assertSuccessfulMigration(connection, "430", "Harden security definer execution privileges");
            assertSuccessfulMigration(connection, "431", "Support exclusive chat prompt edit forks");
            assertSuccessfulMigration(connection, "432", "Add explicit agent source read grants");
            assertSuccessfulMigration(connection, "433", "Add atomic knowledge source ownership transfer");
            assertSuccessfulMigration(connection, "434", "Add knowledge space read memberships");
            assertSuccessfulMigration(connection, "435", "Register manual knowledge pages as canonical sources");
            assertSuccessfulMigration(connection, "438", "Repair manual knowledge page source runtime execute");
            assertSuccessfulMigration(connection, "439", "Allow terminal turn message deletion");
            assertSuccessfulMigration(
                connection,
                "812",
                "Create push evaluator llm settings"
            );
            assertSuccessfulMigration(
                connection,
                "869",
                "Store agent runtime artifacts in postgresql"
            );
            assertSuccessfulMigration(
                connection,
                "870",
                "Add golden source intent fidelity"
            );
            assertSuccessfulMigration(
                connection,
                "871",
                "Add native golden source preparation"
            );
            assertSuccessfulMigration(
                connection,
                "872",
                "Add golden independent control successors"
            );
            assertSuccessfulMigration(
                connection,
                "873",
                "Remove j4 from j7 release contract"
            );
            assertSuccessfulMigration(
                connection,
                "874",
                "Fence project id references for safe project deletion"
            );
            assertSuccessfulMigration(
                connection,
                "875",
                "Fix independent control successor guard"
            );
            assertSuccessfulMigration(
                connection,
                "876",
                "Retire j4 runtime paths"
            );
            assertSuccessfulMigration(
                connection,
                "877",
                "Remove j4 from workspace merge readiness"
            );
            assertSuccessfulMigration(
                connection,
                "878",
                "Align release snapshot binding to five sources"
            );
            assertSuccessfulMigration(
                connection,
                "879",
                "Reconcile golden source intent function privileges"
            );
            assertSuccessfulMigration(
                connection,
                "880",
                "Grant runtime project usage probe privileges"
            );
            assertSuccessfulMigration(
                connection,
                "881",
                "Create rag evaluation golden records"
            );
            assertSuccessfulMigration(
                connection,
                "882",
                "Require project scope for new rag audit records"
            );
            assertSuccessfulMigration(
                connection,
                "883",
                "Add reviewer feedback advisory evaluators"
            );
            assertSuccessfulMigration(
                connection,
                "884",
                "Seed project permissions and backfill existing roles"
            );
            assertSuccessfulMigration(
                connection,
                "885",
                "Canonicalize project name uniqueness"
            );
            assertSuccessfulMigration(
                connection,
                "886",
                "Remove profile release policy selection"
            );
            assertSuccessfulMigration(
                connection,
                "888",
                "Seed push quality dataset permissions and backfill roles"
            );
            assertLatestSuccessfulMigration(connection, "888");
            assertProjectNameUniquenessIndex(connection);
            assertThat(publicTables(connection)).contains(
                    "orchestration_integrity_audit_runs",
                    "orchestration_integrity_audit_findings",
                    "assistant_event_streams",
                    "assistant_turn_event_journal",
                    "audit_events",
                    "audit_event_outbox",
                    "audit_source_expectations",
                    "audit_runtime_source_receipts",
                    "audit_retention_policies",
                    "agent_async_delegation_results",
                    "agent_async_delegation_reentry_outbox",
                    "agent_async_delegation_late_result_journal",
                    "agent_post_run_review_candidate_receipts",
                    "runtime_session_turn_leases",
                    "runtime_capacity_admissions",
                    "agent_runtime_evidence_assessments",
                    "agent_runtime_evidence_claims",
                    "agent_runtime_contradiction_receipts",
                    "agent_context_packet_consumptions",
                    "rag_evaluation_golden_records",
                    "rag_audit_log",
                    "feedback_log"
            );
            assertRagProjectOwnershipSchema(connection);
            assertThat(columns(connection, "agent_source_ingestion_outbox"))
                    .contains("event_type", "event_schema_version");
            assertAssistantEventJournalIsAppendOnly(connection);
            assertPreV331SessionWasBackfilled(connection);
            assertRuntimeStatusConstraintMatchesEnum(connection);
            assertSourceRegistrySchema(connection);
            assertSourceIngestionSchema(connection);
            assertLegacySourceBackfillSchema(connection);
            assertKnowledgePageOwnershipSchema(connection);
            assertEvidenceLedgerSchema(connection);
            assertFileSourceUploadSchema(connection);
            assertSourceIngestionWorkerSchema(connection);
            assertAcceptedTurnBindingSchema(connection);
            assertSignedContextPacketDurabilitySchema(connection);
            assertContextPacketConsumptionSchema(connection);
            assertJ1OperationalSchema(connection);
            assertJ4RuntimeRetirementSchema(connection);
            assertReleaseSnapshotBindingSchema(connection);
            assertRuntimeHashFramingRepairs(connection);
            assertChatDeletionCascadeSchema(connection);
            assertSourceRegistryTriggersEnforceTransitionsAndImmutability(connection);
            assertDeferredReadyLineageGuard(connection);
        }
    }

    private void assertAssistantEventJournalIsAppendOnly(Connection connection) throws SQLException {
        UUID streamId = UUID.randomUUID();
        UUID commandId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        try (PreparedStatement stream = connection.prepareStatement("""
                INSERT INTO assistant_event_streams
                    (stream_id, command_id, session_id, owner_user_id, request_fingerprint)
                VALUES (?, ?, NULL, 'migration-gate', repeat('a', 64))
                """); PreparedStatement event = connection.prepareStatement("""
                INSERT INTO assistant_turn_event_journal
                    (event_id, stream_id, sequence, schema_version, event_type, provenance, envelope_json, terminal)
                VALUES (?, ?, 0, 1, 'content', 'REAL', '{"schemaVersion":1}'::jsonb, FALSE)
                """)) {
            stream.setObject(1, streamId);
            stream.setObject(2, commandId);
            assertThat(stream.executeUpdate()).isOne();
            event.setObject(1, eventId);
            event.setObject(2, streamId);
            assertThat(event.executeUpdate()).isOne();
        }
        try (PreparedStatement mutation = connection.prepareStatement("""
                UPDATE assistant_turn_event_journal SET event_type = 'tampered' WHERE event_id = ?
                """)) {
            mutation.setObject(1, eventId);
            assertThatThrownBy(mutation::executeUpdate)
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("append-only");
        }
    }

    private void seedPreV331Session() throws SQLException {
        try (Connection connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        ); PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO chat_sessions(session_id, user_name, chat_name, created_at, updated_at)
                VALUES (?, 'migration-gate-user', 'pre-v331-session', now(), now())
                """)) {
            statement.setObject(1, PRE_V331_SESSION_ID);
            assertThat(statement.executeUpdate()).isOne();
        }
    }

    private void assertPreV331SessionWasBackfilled(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT branch_kind, active, created_by
                  FROM agent_chat_branches
                 WHERE session_id = ?
                """)) {
            statement.setObject(1, PRE_V331_SESSION_ID);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString("branch_kind")).isEqualTo("DEFAULT");
                assertThat(result.getBoolean("active")).isTrue();
                assertThat(result.getString("created_by")).isEqualTo("v331-backfill");
                assertThat(result.next()).isFalse();
            }
        }
    }

    private void assertSignedContextPacketDurabilitySchema(Connection connection) throws SQLException {
        assertThat(columns(connection, "agent_async_delegations")).contains(
                "context_packet_json",
                "context_packet_digest",
                "context_packet_key_id",
                "context_packet_expires_at",
                "context_packet_schema_version"
        );
        assertThat(userTriggers(connection, "agent_async_delegations"))
                .containsEntry("trg_guard_agent_async_delegation_identity", "O");
    }

    private void assertContextPacketConsumptionSchema(Connection connection) throws SQLException {
        assertThat(columns(connection, "agent_context_packet_consumptions")).contains(
                "packet_id", "packet_digest", "key_id", "schema_version", "purpose",
                "consumer_type", "consumer_id", "handle_id", "operation", "issued_at", "expires_at",
                "consumed_at"
        );
        assertThat(userTriggers(connection, "agent_context_packet_consumptions")).containsKeys(
                "trg_reject_agent_context_packet_consumption_update",
                "trg_reject_agent_context_packet_consumption_delete"
        );
    }

    private void assertJ4RuntimeRetirementSchema(Connection connection) throws SQLException {
        assertThat(userTriggers(connection, "agent_task_workspace_merge_readiness_decisions"))
                .containsEntry("trg_workspace_merge_readiness_no_j4_v876", "O");
        for (String table : Set.of(
                "agent_exploratory_plans",
                "agent_exploratory_runs",
                "agent_exploratory_findings",
                "agent_exploratory_human_reviews",
                "agent_j4_local_browser_receipts",
                "agent_j4_exploration_context_captures",
                "agent_exploratory_review_pauses",
                "agent_exploratory_finding_review_decisions"
        )) {
            assertThat(userTriggers(connection, table))
                    .containsEntry("trg_j4_history_row_fence_v876", "O")
                    .containsEntry("trg_j4_history_truncate_fence_v876", "O");
        }

        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery("""
                SELECT procedure.proname
                FROM pg_proc procedure
                JOIN pg_namespace namespace ON namespace.oid = procedure.pronamespace
                WHERE namespace.nspname = 'public'
                  AND procedure.proname IN (
                      'append_agent_exploratory_plan',
                      'append_agent_exploratory_run',
                      'append_agent_exploratory_findings',
                      'append_agent_exploratory_human_review',
                      'append_j4_local_browser_receipt',
                      'create_agent_j4_exploration_context_capture',
                      'register_agent_exploratory_review_pause',
                      'wait_agent_exploratory_finding_review',
                      'decide_agent_exploratory_finding_review'
                  )
                """)) {
            Set<String> retiredWriteFunctions = new TreeSet<>();
            while (result.next()) {
                retiredWriteFunctions.add(result.getString(1));
            }
            assertThat(retiredWriteFunctions).isEmpty();
        }

        assertThat(functionDefinition(connection, "assess_workspace_merge_readiness")
                .toLowerCase(java.util.Locale.ROOT))
                .doesNotContain("j4_exploratory_ui");
    }

    private void assertReleaseSnapshotBindingSchema(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT constraint_row.convalidated, pg_get_constraintdef(constraint_row.oid)
                FROM pg_constraint constraint_row
                JOIN pg_class relation ON relation.oid = constraint_row.conrelid
                JOIN pg_namespace namespace ON namespace.oid = relation.relnamespace
                WHERE namespace.nspname = 'public'
                  AND relation.relname = 'agent_release_evidence_snapshots'
                  AND constraint_row.conname = 'chk_agent_release_snapshot_binding_v878'
                """)) {
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getBoolean(1)).isFalse();
                assertThat(result.getString(2)).contains("= 5");
                assertThat(result.next()).isFalse();
            }
        }
    }

    private void assertChatDeletionCascadeSchema(Connection connection) throws SQLException {
        assertThat(foreignKeys(connection, "turn_journal_heads"))
                .containsEntry(
                        "fk_turn_journal_session",
                        "FOREIGN KEY (session_id) REFERENCES chat_sessions(session_id) ON DELETE CASCADE"
                )
                .containsEntry(
                        "fk_turn_journal_turn",
                        "FOREIGN KEY (session_id, turn_id) REFERENCES chat_messages(session_id, id) ON DELETE CASCADE"
                );
        assertThat(foreignKeys(connection, "conversation_projection_outbox"))
                .containsEntry(
                        "fk_conversation_projection_outbox_session",
                        "FOREIGN KEY (session_id) REFERENCES chat_sessions(session_id) ON DELETE CASCADE NOT VALID"
                );
        assertThat(foreignKeys(connection, "agent_turn_commits"))
                .containsEntry(
                        "fk_agent_turn_commit_user",
                        "FOREIGN KEY (session_id, turn_id) REFERENCES chat_messages(session_id, id) ON DELETE CASCADE"
                )
                .containsEntry(
                        "fk_agent_turn_commit_assistant",
                        "FOREIGN KEY (assistant_message_id) REFERENCES chat_messages(id) ON DELETE CASCADE"
                );
        assertThat(foreignKeys(connection, "agent_turn_commit_outbox"))
                .containsEntry(
                        "fk_agent_turn_outbox_commit",
                        "FOREIGN KEY (branch_id, turn_id) REFERENCES agent_turn_commits(branch_id, turn_id) ON DELETE CASCADE"
                );
    }

    private void assertRagProjectOwnershipSchema(Connection connection) throws SQLException {
        assertThat(columns(connection, "rag_audit_log")).contains("project_id");
        assertThat(columns(connection, "feedback_log")).contains("project_id");

        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT conname
                  FROM pg_constraint
                 WHERE conname IN ('fk_rag_audit_log_project', 'fk_feedback_log_project')
                """)) {
            try (ResultSet result = statement.executeQuery()) {
                Set<String> names = new java.util.HashSet<>();
                while (result.next()) {
                    names.add(result.getString(1));
                }
                assertThat(names).containsExactlyInAnyOrder(
                        "fk_rag_audit_log_project",
                        "fk_feedback_log_project"
                );
            }
        }

        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT tgname
                  FROM pg_trigger
                 WHERE NOT tgisinternal
                   AND tgname IN (
                       'trg_rag_audit_log_project_required',
                       'trg_feedback_log_project_required'
                   )
                """)) {
            try (ResultSet result = statement.executeQuery()) {
                Set<String> names = new java.util.HashSet<>();
                while (result.next()) {
                    names.add(result.getString(1));
                }
                assertThat(names).containsExactlyInAnyOrder(
                        "trg_rag_audit_log_project_required",
                        "trg_feedback_log_project_required"
                );
            }
        }
    }

    private void assertSuccessfulMigration(
            Connection connection,
            String version,
            String description
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT description, success
                FROM flyway_schema_history
                WHERE version = ?
                """)) {
            statement.setString(1, version);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).as("Flyway migration V%s exists", version).isTrue();
                assertThat(result.getString("description")).isEqualTo(description);
                assertThat(result.getBoolean("success")).isTrue();
                assertThat(result.next()).as("Flyway migration V%s is unique", version).isFalse();
            }
        }
    }

    private void assertLatestSuccessfulMigration(Connection connection, String expectedVersion) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT version, success
                FROM flyway_schema_history
                WHERE version IS NOT NULL
                ORDER BY installed_rank DESC
                LIMIT 1
                """)) {
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).as("Flyway history contains a latest versioned migration").isTrue();
                assertThat(result.getString("version"))
                        .as("the migration gate must explicitly cover the repository's latest schema")
                        .isEqualTo(expectedVersion);
                assertThat(result.getBoolean("success")).isTrue();
                assertThat(result.next()).isFalse();
            }
        }
    }

    private void assertProjectNameUniquenessIndex(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT indexdef
                  FROM pg_indexes
                 WHERE schemaname = 'public'
                   AND tablename = 'test_case_projects'
                   AND indexname = 'uq_test_case_projects_normalized_name'
                """)) {
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).as("canonical project-name index exists").isTrue();
                assertThat(result.getString("indexdef"))
                        .containsIgnoringCase("UNIQUE INDEX")
                        .containsIgnoringCase("lower")
                        .containsIgnoringCase("btrim");
                assertThat(result.next()).isFalse();
            }
        }
    }

    private void assertRuntimeHashFramingRepairs(Connection connection) throws SQLException {
        String helper = functionDefinition(connection, "agent_runtime_hash_frame_v1");
        assertThat(helper)
                .containsIgnoringCase("octet_length(convert_to")
                .doesNotContainIgnoringCase("chr(0)");

        for (String function : Set.of(
                "agent_release_selection_hash",
                "agent_release_review_request_hash",
                "agent_release_review_resume_hash",
                "decide_agent_release_gate_review",
                "publish_agent_release_gate_locally",
                "agent_exploratory_review_pause_hash",
                "agent_exploratory_finding_review_decision_hash",
                "agent_exploratory_finding_review_receipt_hash",
                "workspace_j5_dangerous_approval_decision_hash",
                "decide_workspace_j5_dangerous_approval"
        )) {
            assertThat(functionDefinition(connection, function))
                    .as("V404 must replace the broken NUL framing in %s", function)
                    .contains("agent_runtime_hash_frame_v1")
                    .doesNotContainIgnoringCase("chr(0)");
        }

        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT
                    agent_runtime_hash_frame_v1('домен', ARRAY['a|b', 'я']) AS first_frame,
                    agent_runtime_hash_frame_v1('домен', ARRAY['a', 'b|я']) AS second_frame,
                    agent_runtime_hash_frame_v1('домен', ARRAY['a|b', 'я']) AS replay_frame
                """)) {
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                String first = result.getString("first_frame");
                assertThat(first).isEqualTo("10:домен;3:a|b;2:я;");
                assertThat(result.getString("second_frame")).isNotEqualTo(first);
                assertThat(result.getString("replay_frame")).isEqualTo(first);
                assertThat(result.next()).isFalse();
            }
        }

        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT
                    length(agent_release_selection_hash(
                        gen_random_uuid(), 'release', '1', 'candidate', 'staging',
                        repeat('a', 40), TIMESTAMPTZ '2026-01-01 00:00:00+00',
                        repeat('b', 64), repeat('c', 64), '[]'::jsonb)) AS selection_hash,
                    length(agent_release_review_request_hash(
                        gen_random_uuid(), gen_random_uuid(), gen_random_uuid(),
                        gen_random_uuid(), gen_random_uuid(), gen_random_uuid(),
                        repeat('a', 64), repeat('b', 64), 'GO', 'qa-lead',
                        TIMESTAMPTZ '2026-01-01 00:00:00+00',
                        TIMESTAMPTZ '2026-01-01 01:00:00+00')) AS review_hash,
                    length(agent_release_review_resume_hash(
                        gen_random_uuid(), gen_random_uuid(), gen_random_uuid(),
                        gen_random_uuid(), gen_random_uuid(), 'ACKNOWLEDGED',
                        repeat('c', 64), TIMESTAMPTZ '2026-01-01 00:00:00+00')) AS resume_hash,
                    length(agent_exploratory_review_pause_hash(
                        gen_random_uuid(), gen_random_uuid(), gen_random_uuid(),
                        gen_random_uuid(), gen_random_uuid(), gen_random_uuid(),
                        gen_random_uuid(), gen_random_uuid(), gen_random_uuid(),
                        gen_random_uuid(), repeat('d', 64), repeat('e', 64),
                        'reviewer', 'pause-key',
                        TIMESTAMPTZ '2026-01-01 00:00:00+00')) AS pause_hash,
                    length(agent_exploratory_finding_review_decision_hash(
                        gen_random_uuid(), gen_random_uuid(), gen_random_uuid(),
                        gen_random_uuid(), 'CONFIRMED', TRUE, 'reviewer',
                        repeat('f', 64), 'decision-key',
                        TIMESTAMPTZ '2026-01-01 00:00:00+00')) AS finding_hash,
                    length(workspace_j5_dangerous_approval_decision_hash(
                        gen_random_uuid(), gen_random_uuid(), gen_random_uuid(),
                        repeat('1', 64), 'APPROVED', 'reviewer', repeat('2', 64),
                        'approval-key',
                        TIMESTAMPTZ '2026-01-01 00:00:00+00')) AS approval_hash
                """)) {
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                for (String column : Set.of(
                        "selection_hash", "review_hash", "resume_hash",
                        "pause_hash", "finding_hash", "approval_hash")) {
                    assertThat(result.getInt(column)).as(column).isEqualTo(64);
                }
                assertThat(result.next()).isFalse();
            }
        }
    }

    private void assertRuntimeStatusConstraintMatchesEnum(Connection connection) throws SQLException {
        Set<String> databaseStatuses = checkConstraintValues(
                connection,
                "chat_messages",
                "chk_chat_messages_runtime_status"
        );
        Set<String> javaStatuses = Arrays.stream(AgentRuntimeStatus.values())
                .map(Enum::name)
                .collect(Collectors.toCollection(TreeSet::new));

        assertThat(databaseStatuses)
                .as("V320 runtime_status values must exactly match AgentRuntimeStatus")
                .isEqualTo(javaStatuses);
    }

    private void assertJ1OperationalSchema(Connection connection) throws SQLException {
        assertThat(publicTables(connection)).contains(
                "agent_requirement_publish_pauses",
                "agent_requirement_publish_pause_approvals",
                "agent_requirement_publish_resume_events",
                "agent_requirement_local_tms_receipts",
                "agent_requirement_local_tms_case_results"
        );
        assertThat(columns(connection, "test_cases")).contains("j1_revision");
        assertThat(constraintDefinition(
                connection,
                "agent_runtime_tasks",
                "chk_agent_runtime_tasks_status",
                "c"
        )).contains("WAITING_APPROVAL");
        assertThat(userTriggers(connection, "agent_runtime_tasks"))
                .containsEntry("trg_agent_runtime_task_workspace_waiting_approval", "O");
        for (String table : Set.of(
                "agent_requirement_publish_pauses",
                "agent_requirement_publish_pause_approvals",
                "agent_requirement_publish_resume_events",
                "agent_requirement_local_tms_receipts",
                "agent_requirement_local_tms_case_results"
        )) {
            assertThat(userTriggers(connection, table))
                    .containsEntry("trg_j1_operational_append_only", "O");
        }
        assertThat(constraintDefinition(
                connection,
                "agent_requirement_publish_pause_approvals",
                "chk_requirement_publish_pause_approval_exact_hash",
                "c"
        )).contains("requirement_publish_pause_link_hash");
        assertThat(constraintDefinition(
                connection,
                "agent_requirement_publish_resume_events",
                "chk_requirement_publish_resume_exact_hash",
                "c"
        )).contains("requirement_publish_resume_hash");
    }

    private void assertSourceRegistrySchema(Connection connection) throws SQLException {
        assertThat(publicTables(connection))
                .contains("agent_sources", "agent_source_versions", "agent_session_artifact_bindings");

        assertThat(checkConstraintValues(
                connection,
                "agent_source_versions",
                "chk_agent_source_versions_status"
        )).containsExactlyInAnyOrder(
                "UPLOADED",
                "EXTRACTING",
                "INDEXING",
                "READY",
                "FAILED",
                "QUARANTINED",
                "DELETED"
        );

        assertThat(foreignKeys(connection, "agent_sources"))
                .containsEntry(
                        "fk_agent_sources_current_version",
                        "FOREIGN KEY (source_id, current_version_id) REFERENCES agent_source_versions(source_id, version_id) DEFERRABLE INITIALLY DEFERRED"
                );
        assertThat(foreignKeys(connection, "agent_source_versions"))
                .containsEntry(
                        "agent_source_versions_source_id_fkey",
                        "FOREIGN KEY (source_id) REFERENCES agent_sources(source_id) ON DELETE RESTRICT"
                );
        assertThat(foreignKeys(connection, "agent_session_artifact_bindings"))
                .containsEntry(
                        "agent_session_artifact_bindings_session_id_fkey",
                        "FOREIGN KEY (session_id) REFERENCES chat_sessions(session_id) ON DELETE CASCADE"
                )
                .containsEntry(
                        "fk_agent_session_artifact_binding_version",
                        "FOREIGN KEY (source_id, version_id) REFERENCES agent_source_versions(source_id, version_id) ON DELETE RESTRICT"
                );

        assertThat(userTriggers(connection, "agent_source_versions"))
                .containsEntry("trg_agent_source_version_identity_immutable", "O")
                .containsEntry("trg_agent_source_version_status_transition", "O")
                .containsEntry("trg_agent_source_ready_indexing_receipt", "O")
                .hasSize(3);
        assertThat(userTriggers(connection, "agent_session_artifact_bindings"))
                .containsEntry("trg_agent_session_binding_scope_snapshot", "O")
                .containsEntry("trg_agent_session_binding_coordinates", "O")
                .containsEntry("trg_agent_session_binding_identity_immutable", "O")
                .hasSize(3);
    }

    private void assertAcceptedTurnBindingSchema(Connection connection) throws SQLException {
        assertThat(publicTables(connection)).contains(
                "agent_chat_branches",
                "agent_session_artifact_binding_origins"
        );
        assertThat(foreignKeys(connection, "agent_session_artifact_bindings"))
                .containsKey("fk_agent_session_binding_registered_branch");
        assertThat(foreignKeys(connection, "agent_session_artifact_binding_origins"))
                .containsKeys(
                        "agent_session_artifact_binding_origins_binding_id_fkey",
                        "fk_agent_session_binding_origin"
                );
        assertThat(userTriggers(connection, "agent_chat_branches"))
                .containsKeys(
                        "trg_agent_chat_branch_lineage_and_cas",
                        "trg_agent_chat_branch_identity_immutable"
                );
        assertThat(userTriggers(connection, "agent_session_artifact_binding_origins"))
                .containsKeys(
                        "trg_agent_session_binding_origin_lineage",
                        "trg_agent_session_binding_origin_append_only"
                );
    }

    private void assertSourceIngestionSchema(Connection connection) throws SQLException {
        assertThat(publicTables(connection))
                .contains("agent_source_ingestion_outbox", "agent_source_backfill_runs");

        assertThat(checkConstraintValues(
                connection,
                "agent_source_ingestion_outbox",
                "chk_agent_source_ingestion_outbox_stage"
        )).containsExactlyInAnyOrder("EXTRACTION", "INDEXING");
        assertThat(checkConstraintValues(
                connection,
                "agent_source_ingestion_outbox",
                "chk_agent_source_ingestion_outbox_status"
        )).containsExactlyInAnyOrder(
                "PENDING",
                "CLAIMED",
                "RETRY_WAIT",
                "COMPLETED",
                "DEAD_LETTER"
        );
        assertThat(checkConstraintValues(
                connection,
                "agent_source_backfill_runs",
                "chk_agent_source_backfill_runs_status"
        )).containsExactlyInAnyOrder(
                "RUNNING",
                "COMPLETED",
                "COMPLETED_WITH_QUARANTINE",
                "FAILED",
                "CANCELLED"
        );
        assertThat(foreignKeys(connection, "agent_source_ingestion_outbox"))
                .containsEntry(
                        "fk_agent_source_ingestion_outbox_version",
                        "FOREIGN KEY (source_id, version_id) REFERENCES agent_source_versions(source_id, version_id) ON DELETE RESTRICT"
                );
    }

    private void assertEvidenceLedgerSchema(Connection connection) throws SQLException {
        assertThat(publicTables(connection))
                .contains("agent_runtime_evidence", "agent_runtime_citation_links");
        assertThat(checkConstraintValues(
                connection,
                "agent_runtime_evidence",
                "chk_agent_runtime_evidence_method"
        )).containsExactlyInAnyOrder(
                "RAW",
                "FTS",
                "VECTOR",
                "SOURCE_READ",
                "SOURCE_SEARCH",
                "CHILD"
        );
        assertThat(constraintDefinition(
                connection,
                "agent_runtime_evidence",
                "chk_agent_runtime_evidence_chat_coordinates",
                "c"
        )).contains("session_id IS NULL", "branch_id IS NOT NULL", "turn_id IS NOT NULL");
        assertThat(constraintDefinition(
                connection,
                "agent_runtime_evidence",
                "chk_agent_runtime_evidence_distinct_coordinates",
                "c"
        )).contains("run_id <> tool_call_id", "branch_id <> turn_id");
        assertThat(foreignKeys(connection, "agent_runtime_evidence"))
                .containsEntry(
                        "fk_agent_runtime_evidence_source_version",
                        "FOREIGN KEY (source_id, version_id) REFERENCES agent_source_versions(source_id, version_id) ON DELETE RESTRICT"
                );
        assertThat(userTriggers(connection, "agent_runtime_evidence"))
                .containsEntry("trg_agent_runtime_evidence_validate", "O")
                .containsEntry("trg_agent_runtime_evidence_append_only", "O")
                .containsEntry("trg_runtime_evidence_derive_assessment", "O")
                .hasSize(3);
        assertThat(userTriggers(connection, "agent_runtime_citation_links"))
                .containsEntry("trg_agent_runtime_citation_validate", "O")
                .hasSize(1);
        assertThat(functionDefinition(connection, "validate_agent_runtime_citation_link"))
                .contains("evidence_session_id IS NULL")
                .contains("evidence_branch_id IS NULL")
                .contains("evidence_turn_id IS NULL")
                .contains("evidence_turn_id IS DISTINCT FROM message_turn_id");
    }

    private void assertFileSourceUploadSchema(Connection connection) throws SQLException {
        assertThat(publicTables(connection))
                .contains("agent_source_file_upload_receipts");
        assertThat(foreignKeys(connection, "agent_source_file_upload_receipts"))
                .containsKeys(
                        "fk_agent_source_file_upload_receipt_version",
                        "fk_agent_source_file_upload_receipt_event"
                );
        assertThat(userTriggers(connection, "agent_source_file_upload_receipts"))
                .containsEntry("trg_agent_source_file_upload_receipt_validate", "O")
                .containsEntry("trg_agent_source_file_upload_receipt_append_only", "O")
                .containsEntry("trg_agent_source_ready_upload_lineage_deferred", "O")
                .hasSize(3);
        assertThat(userTriggers(connection, "agent_source_ingestion_outbox"))
                .containsEntry("trg_agent_source_file_outbox_lineage", "O")
                .containsEntry("trg_guard_agent_source_ingestion_event_identity", "O")
                .hasSize(2);
    }

    private void assertSourceIngestionWorkerSchema(Connection connection) throws SQLException {
        assertThat(publicTables(connection))
                .contains("agent_source_extraction_results", "agent_source_indexing_receipts");
        assertThat(foreignKeys(connection, "agent_source_extraction_results"))
                .containsKeys(
                        "fk_agent_source_extraction_result_version",
                        "fk_agent_source_extraction_result_event"
                );
        assertThat(foreignKeys(connection, "agent_source_indexing_receipts"))
                .containsKeys(
                        "fk_agent_source_indexing_receipt_version",
                        "fk_agent_source_indexing_receipt_extraction",
                        "fk_agent_source_indexing_receipt_event"
                );
        assertThat(userTriggers(connection, "agent_source_extraction_results"))
                .containsEntry("trg_agent_source_extraction_result_validate", "O")
                .containsEntry("trg_agent_source_extraction_result_append_only", "O")
                .hasSize(2);
        assertThat(userTriggers(connection, "agent_source_indexing_receipts"))
                .containsEntry("trg_agent_source_indexing_receipt_validate", "O")
                .containsEntry("trg_agent_source_indexing_receipt_append_only", "O")
                .hasSize(2);
        assertThat(userTriggers(connection, "agent_source_legacy_version_lineage"))
                .containsEntry("trg_agent_source_ready_legacy_lineage_deferred", "O");
    }

    private void assertLegacySourceBackfillSchema(Connection connection) throws SQLException {
        assertThat(publicTables(connection))
                .contains("agent_source_legacy_origins", "agent_source_legacy_version_lineage");
        assertThat(checkConstraintValues(
                connection,
                "agent_source_legacy_origins",
                "chk_agent_source_legacy_origins_state"
        )).containsExactlyInAnyOrder(
                "DISCOVERED",
                "MIGRATED",
                "RECONCILED",
                "QUARANTINED",
                "FAILED"
        );
        assertThat(foreignKeys(connection, "agent_source_legacy_version_lineage"))
                .containsKeys(
                        "fk_agent_source_legacy_lineage_origin",
                        "fk_agent_source_legacy_lineage_version",
                        "fk_agent_source_legacy_lineage_previous_version"
                );
    }

    private void assertKnowledgePageOwnershipSchema(Connection connection) throws SQLException {
        assertThat(columns(connection, "knowledge_pages"))
                .contains("source_owner_id");
        assertThat(userTriggers(connection, "knowledge_pages"))
                .containsEntry("trg_knowledge_page_source_owner_snapshot", "O");
    }

    private void assertSourceRegistryTriggersEnforceTransitionsAndImmutability(
            Connection connection
    ) throws SQLException {
        UUID sessionId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();

        execute(connection, """
                INSERT INTO chat_sessions(session_id, user_name, chat_name, created_at, updated_at)
                VALUES ('%s', 'migration-gate', 'migration-gate', now(), now())
                """.formatted(sessionId));
        execute(connection, """
                INSERT INTO agent_sources(source_id, owner_id, access_scope, display_name, normalized_name)
                VALUES ('%s', 'migration-gate', 'OWNER', 'fixture.txt', 'fixture.txt')
                """.formatted(sourceId));
        execute(connection, """
                INSERT INTO agent_source_versions(
                    version_id, source_id, version_number, content_hash, storage_uri, mime_type, content_size_bytes
                ) VALUES ('%s', '%s', 1, '%s', 's3://migration-gate/fixture.txt', 'text/plain', 7)
                """.formatted(versionId, sourceId, "a".repeat(64)));

        assertThatThrownBy(() -> execute(connection, """
                UPDATE agent_source_versions SET content_hash = '%s' WHERE version_id = '%s'
                """.formatted("b".repeat(64), versionId)))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("immutable");

        execute(connection, statusUpdate(versionId, "EXTRACTING", false));
        execute(connection, statusUpdate(versionId, "INDEXING", false));
        execute(connection, statusUpdate(versionId, "READY", true));

        assertThatThrownBy(() -> execute(connection, statusUpdate(versionId, "EXTRACTING", false)))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("invalid agent source version status transition");

        UUID branchId = AgentRuntimeCorrelationIds.defaultBranchIdForSession(sessionId);
        UUID turnId = UUID.randomUUID();
        execute(connection, """
                INSERT INTO chat_messages(id, session_id, role, content, created_at)
                VALUES ('%s', '%s', 'USER', 'migration gate accepted turn', now())
                """.formatted(turnId, sessionId));
        assertThatThrownBy(() -> execute(
                connection,
                bindingInsert(sessionId, branchId, turnId, sourceId, versionId, "wrong-owner")
        ))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("binding ACL snapshot does not match current agent source scope");

        execute(connection, bindingInsert(
                sessionId,
                branchId,
                turnId,
                sourceId,
                versionId,
                "migration-gate"
        ));
    }

    private void assertDeferredReadyLineageGuard(Connection connection) throws SQLException {
        UUID sourceId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        connection.setAutoCommit(false);
        try {
            execute(connection, """
                    INSERT INTO agent_source_backfill_runs(
                        run_id, run_key, status, started_at, created_at, updated_at
                    ) VALUES ('%s', 'migration-gate-deferred-%s', 'RUNNING', now(), now(), now())
                    """.formatted(runId, runId));
            execute(connection, """
                    INSERT INTO agent_sources(
                        source_id, owner_id, access_scope, display_name, normalized_name
                    ) VALUES ('%s', 'migration-gate', 'OWNER', 'deferred.txt', 'deferred.txt')
                    """.formatted(sourceId));
            execute(connection, """
                    INSERT INTO agent_source_versions(
                        version_id, source_id, version_number, content_hash, storage_uri,
                        mime_type, content_size_bytes, status, ready_at
                    ) VALUES ('%s', '%s', 1, '%s', 'file:///deferred.txt',
                              'text/plain', 1, 'READY', now())
                    """.formatted(versionId, sourceId, "d".repeat(64)));
            execute(connection, """
                    INSERT INTO agent_source_legacy_origins(
                        origin_type, origin_id, source_id, canonical_origin_type,
                        canonical_origin_id, relation_type, state,
                        last_observed_content_hash, last_version_id,
                        first_backfill_run_id, last_backfill_run_id
                    ) VALUES (
                        'FILE_METADATA', '%s', '%s', 'FILE_METADATA', '%s',
                        'CANONICAL', 'MIGRATED', '%s', '%s', '%s', '%s'
                    )
                    """.formatted(
                    fileId, sourceId, fileId, "d".repeat(64), versionId, runId, runId
            ));
            execute(connection, """
                    INSERT INTO agent_source_legacy_version_lineage(
                        origin_type, origin_id, source_id, version_id, version_number,
                        content_hash, storage_uri, raw_size_bytes, backfill_run_id
                    ) VALUES (
                        'FILE_METADATA', '%s', '%s', '%s', 1,
                        '%s', 'file:///deferred.txt', 1, '%s'
                    )
                    """.formatted(fileId, sourceId, versionId, "d".repeat(64), runId));

            assertThatThrownBy(connection::commit)
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("cannot be committed without an indexing receipt");
            connection.rollback();
        } finally {
            if (!connection.getAutoCommit()) {
                connection.rollback();
                connection.setAutoCommit(true);
            }
        }
    }

    private String statusUpdate(UUID versionId, String status, boolean ready) {
        return """
                UPDATE agent_source_versions
                SET status = '%s', ready_at = %s, updated_at = now()
                WHERE version_id = '%s'
                """.formatted(status, ready ? "now()" : "NULL", versionId);
    }

    private String bindingInsert(
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            UUID sourceId,
            UUID versionId,
            String ownerId
    ) {
        return """
                INSERT INTO agent_session_artifact_bindings(
                    session_id,
                    branch_id,
                    turn_id,
                    source_id,
                    version_id,
                    owner_id,
                    access_scope,
                    binding_type,
                    alias_at_bind_time,
                    bound_by
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', 'OWNER', 'EXPLICIT', 'fixture.txt', 'USER'
                )
                """.formatted(sessionId, branchId, turnId, sourceId, versionId, ownerId);
    }

    private Set<String> publicTables(Connection connection) throws SQLException {
        Set<String> tables = new TreeSet<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT table_name
                FROM information_schema.tables
                WHERE table_schema = 'public'
                """); ResultSet result = statement.executeQuery()) {
            while (result.next()) {
                tables.add(result.getString(1));
            }
        }
        return tables;
    }

    private Set<String> checkConstraintValues(
            Connection connection,
            String table,
            String constraint
    ) throws SQLException {
        String definition = constraintDefinition(connection, table, constraint, "c");
        Set<String> values = new TreeSet<>();
        Matcher matcher = QUOTED_CHECK_VALUE.matcher(definition);
        while (matcher.find()) {
            values.add(matcher.group(1));
        }
        return values;
    }

    private String constraintDefinition(
            Connection connection,
            String table,
            String constraint,
            String type
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT pg_get_constraintdef(constraint_row.oid)
                FROM pg_constraint constraint_row
                JOIN pg_class relation ON relation.oid = constraint_row.conrelid
                JOIN pg_namespace namespace ON namespace.oid = relation.relnamespace
                WHERE namespace.nspname = 'public'
                  AND relation.relname = ?
                  AND constraint_row.conname = ?
                  AND constraint_row.contype = ?
                """)) {
            statement.setString(1, table);
            statement.setString(2, constraint);
            statement.setString(3, type);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).as("constraint %s.%s exists", table, constraint).isTrue();
                String definition = result.getString(1);
                assertThat(result.next()).as("constraint %s.%s is unique", table, constraint).isFalse();
                return definition;
            }
        }
    }

    private Map<String, String> foreignKeys(Connection connection, String table) throws SQLException {
        Map<String, String> keys = new LinkedHashMap<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT constraint_row.conname, pg_get_constraintdef(constraint_row.oid)
                FROM pg_constraint constraint_row
                JOIN pg_class relation ON relation.oid = constraint_row.conrelid
                JOIN pg_namespace namespace ON namespace.oid = relation.relnamespace
                WHERE namespace.nspname = 'public'
                  AND relation.relname = ?
                  AND constraint_row.contype = 'f'
                ORDER BY constraint_row.conname
                """)) {
            statement.setString(1, table);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    keys.put(result.getString(1), result.getString(2));
                }
            }
        }
        return keys;
    }

    private Set<String> columns(Connection connection, String table) throws SQLException {
        Set<String> columns = new TreeSet<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT column_name
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name = ?
                """)) {
            statement.setString(1, table);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    columns.add(result.getString(1));
                }
            }
        }
        return columns;
    }

    private Map<String, String> userTriggers(Connection connection, String table) throws SQLException {
        Map<String, String> triggers = new LinkedHashMap<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT trigger_row.tgname, trigger_row.tgenabled
                FROM pg_trigger trigger_row
                JOIN pg_class relation ON relation.oid = trigger_row.tgrelid
                JOIN pg_namespace namespace ON namespace.oid = relation.relnamespace
                WHERE namespace.nspname = 'public'
                  AND relation.relname = ?
                  AND NOT trigger_row.tgisinternal
                ORDER BY trigger_row.tgname
                """)) {
            statement.setString(1, table);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    triggers.put(result.getString(1), result.getString(2));
                }
            }
        }
        return triggers;
    }

    private String functionDefinition(Connection connection, String functionName) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT pg_get_functiondef(procedure.oid)
                FROM pg_proc procedure
                JOIN pg_namespace namespace ON namespace.oid = procedure.pronamespace
                WHERE namespace.nspname = 'public'
                  AND procedure.proname = ?
                """)) {
            statement.setString(1, functionName);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).as("function %s exists", functionName).isTrue();
                String definition = result.getString(1);
                assertThat(result.next()).as("function %s is unique", functionName).isFalse();
                return definition;
            }
        }
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
