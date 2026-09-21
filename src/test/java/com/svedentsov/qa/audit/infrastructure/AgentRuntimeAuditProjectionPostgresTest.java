package com.svedentsov.qa.audit.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.application.AgentRuntimeAuditEventMapper;
import com.svedentsov.qa.audit.application.AgentRuntimeAuditProjector;
import com.svedentsov.qa.audit.application.AgentOpsCanonicalAuditMapper;
import com.svedentsov.qa.audit.application.AgentOpsLegacyAuditProjector;
import com.svedentsov.qa.audit.application.AuditEventFactory;
import com.svedentsov.qa.audit.application.AuditRuntimeCompletenessSnapshot;
import com.svedentsov.qa.audit.application.AuditRuntimeProducerCompleteness;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.application.LegacyAgentExecutionAuditEventMapper;
import com.svedentsov.qa.audit.application.LegacyAgentExecutionAuditProjector;
import com.svedentsov.qa.audit.application.ScheduleAuditEventMapper;
import com.svedentsov.qa.audit.application.ScheduleAuditProjector;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.r2dbc.spi.ConnectionFactories;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.infrastructure.PushQualityMigrationTestSupport.migrateAllPending;
import static org.assertj.core.api.Assertions.assertThat;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AgentRuntimeAuditProjectionPostgresTest {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres")
    )
            .withDatabaseName("qa_agent_runtime_audit_projection")
            .withUsername("qa")
            .withPassword("qa");

    private static DatabaseClient databaseClient;
    private static AgentRuntimeAuditProjectionRepository sourceRepository;
    private static AgentRuntimeAuditEventMapper mapper;
    private static AuditEventFactory eventFactory;
    private static PostgresAuditEventStore eventStore;
    private static AgentRuntimeAuditProjector projector;
    private static ScheduleAuditProjector scheduleProjector;
    private static AgentOpsLegacyAuditProjector agentOpsProjector;
    private static LegacyAgentExecutionAuditProjector legacyAgentHistoryProjector;

    @BeforeAll
    static void setUp() throws Exception {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        Flyway flyway = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .load();
        migrateAllPending(flyway);

        databaseClient = DatabaseClient.create(ConnectionFactories.get(
                "r2dbc:postgresql://%s:%s@%s:%d/%s".formatted(
                        POSTGRES.getUsername(), POSTGRES.getPassword(), POSTGRES.getHost(),
                        POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT),
                        POSTGRES.getDatabaseName()
                )
        ));
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        eventFactory = new AuditEventFactory(objectMapper, "test");
        eventStore = new PostgresAuditEventStore(databaseClient, objectMapper, eventFactory);
        sourceRepository = new AgentRuntimeAuditProjectionRepository(databaseClient);
        AuditTrustedContextResolver contextResolver = new AuditTrustedContextResolver(
                new SecurityContextAccessor("")
        );
        mapper = new AgentRuntimeAuditEventMapper(contextResolver);
        projector = new AgentRuntimeAuditProjector(sourceRepository, mapper, eventFactory, eventStore);
        scheduleProjector = new ScheduleAuditProjector(
                new ScheduleAuditProjectionRepository(databaseClient),
                new ScheduleAuditEventMapper(contextResolver),
                eventFactory,
                eventStore
        );
        agentOpsProjector = new AgentOpsLegacyAuditProjector(
                new AgentOpsAuditProjectionRepository(databaseClient),
                new AgentOpsCanonicalAuditMapper(contextResolver),
                eventFactory,
                eventStore
        );
        legacyAgentHistoryProjector = new LegacyAgentExecutionAuditProjector(
                new LegacyAgentExecutionAuditProjectionRepository(databaseClient),
                new LegacyAgentExecutionAuditEventMapper(contextResolver),
                eventFactory,
                eventStore
        );

        seedNativeRunStart();
        seedScheduleAndAgentOpsEvents();
    }

    @AfterAll
    static void tearDown() {
        POSTGRES.stop();
    }

    @Test
    @Order(1)
    void resumesPartialProjectionWithoutDuplicatesOrAiContentCopy() {
        AgentRuntimeAuditProjectionRow source = sourceRepository.findUnprojected(10).single().block();
        assertThat(source).isNotNull();

        var firstProjection = mapper.map(source).getFirst();
        eventStore.append(eventFactory.materializeProjection(
                firstProjection.draft(), firstProjection.trustedContext()
        )).block();

        AgentRuntimeAuditProjector.ProjectionResult recovered = projector.projectBatch(10).block();
        AgentRuntimeAuditProjector.ProjectionResult rerun = projector.projectBatch(10).block();

        assertThat(recovered).isEqualTo(new AgentRuntimeAuditProjector.ProjectionResult(1, 2));
        assertThat(rerun).isEqualTo(AgentRuntimeAuditProjector.ProjectionResult.empty());
        assertThat(scalar("SELECT count(*) FROM audit_events WHERE source_system = 'agent-runtime'"))
                .isEqualTo(2L);
        assertThat(scalar("""
                SELECT count(*) FROM audit_events
                 WHERE source_system = 'agent-runtime'
                   AND source_record_type = 'agent_runtime_native_events'
                   AND source_sequence IN (0, 1)
                """)).isEqualTo(2L);
        assertThat(text("""
                SELECT string_agg(canonical_payload, '') FROM audit_events
                 WHERE source_system = 'agent-runtime'
                """)).doesNotContain("PRIVATE_AI_CONTENT", "answer", "prompt");
        assertThat(text("""
                SELECT string_agg(actor_type || ':' || actor_id || ':' || initiator_type || ':' || initiator_id, ',')
                  FROM audit_events WHERE source_system = 'agent-runtime'
                """)).contains("AGENT:orchestration-runtime:SYSTEM:agent-runtime");
    }

    @Test
    @Order(2)
    void projectsScheduleAndApprovedAgentOpsHistoryWithoutLegacyFreeText() {
        assertThat(scheduleProjector.projectBatch(10).block()).isEqualTo(2L);
        assertThat(scheduleProjector.projectBatch(10).block()).isZero();
        assertThat(agentOpsProjector.projectBatch(20).block()).isEqualTo(14L);
        assertThat(agentOpsProjector.projectBatch(10).block()).isZero();
        assertThat(legacyAgentHistoryProjector.projectBatch(10).block()).isEqualTo(1L);
        assertThat(legacyAgentHistoryProjector.projectBatch(10).block()).isZero();

        assertThat(text("""
                SELECT string_agg(event_type || ':' || actor_type || ':' || actor_id, ',')
                  FROM audit_events
                 WHERE source_system = 'schedule'
                """)).contains(
                        "system.scheduler.job_started:SYSTEM:scheduler",
                        "system.scheduler.job_failed:SYSTEM:scheduler"
                );
        assertThat(text("""
                SELECT string_agg(event_type || ':' || provenance || ':' || initiator_type, ',')
                  FROM audit_events
                 WHERE source_system = 'agentops'
                """)).contains("agent.run.failed:LEGACY_UNVERIFIED:SYSTEM");
        assertThat(text("""
                SELECT string_agg(canonical_payload || metadata::text, '')
                  FROM audit_events
                 WHERE source_system IN ('schedule', 'agentops', 'legacy-agent-history')
                """)).doesNotContain(
                        "PRIVATE_SCHEDULE_MESSAGE", "PRIVATE_AGENTOPS_COMMENT",
                        "PRIVATE_LEGACY_INPUT", "PRIVATE_LEGACY_OUTPUT",
                        "PRIVATE_LEGACY_SUMMARY", "PRIVATE_LEGACY_ERROR"
                );
        assertThat(text("""
                SELECT string_agg(event_type || ':' || provenance || ':' || initiator_type, ',')
                  FROM audit_events
                 WHERE source_system = 'legacy-agent-history'
                """)).contains("agent.run.failed:LEGACY_UNVERIFIED:SYSTEM");
    }

    @Test
    @Order(3)
    void projectsDelegationOnlyFromCompleteDurableParentChildCoordinates() throws Exception {
        DelegationCoordinates coordinates = seedDurableDelegation();

        var sourceRows = sourceRepository.findUnprojected(20)
                .filter(row -> coordinates.parentRunId().equals(row.runId()))
                .collectList().block();
        assertThat(sourceRows).isNotNull().hasSize(3);
        var delegationEvents = sourceRows.stream()
                .flatMap(row -> mapper.map(row).stream())
                .filter(projection -> projection.draft().eventType().startsWith("agent.delegation."))
                .toList();
        assertThat(delegationEvents).extracting(projection -> projection.draft().eventType())
                .containsExactlyInAnyOrder("agent.delegation.started", "agent.delegation.completed");
        assertThat(delegationEvents).allSatisfy(projection -> {
            assertThat(projection.trustedContext().correlation().runId())
                    .isEqualTo(coordinates.childRunId());
            assertThat(projection.trustedContext().correlation().executionId())
                    .isEqualTo(coordinates.childExecutionId());
            assertThat(projection.trustedContext().correlation().parentRunId())
                    .isEqualTo(coordinates.parentRunId());
            assertThat(projection.draft().metadata())
                    .containsEntry("parentExecutionId", coordinates.parentExecutionId().toString());
        });

        assertThat(projector.projectBatch(20).block())
                .isEqualTo(new AgentRuntimeAuditProjector.ProjectionResult(3, 5));
        assertThat(scalar("""
                SELECT count(*)
                  FROM audit_events
                 WHERE source_system = 'agent-runtime'
                   AND event_type LIKE 'agent.delegation.%%'
                   AND run_id = '%s'
                   AND execution_id = '%s'
                   AND parent_run_id = '%s'
                """.formatted(
                coordinates.childRunId(), coordinates.childExecutionId(), coordinates.parentRunId()
        ))).isEqualTo(2L);
        assertThat(agentExpectationCount(coordinates.parentRunId())).isEqualTo(5L);
    }

    @Test
    @Order(4)
    void rechecksDelegationWhenDurableRowPrecedesNativeEventsAndKeepsFailureParity()
            throws Exception {
        DelegationCoordinates coordinates = seedDurableDelegation(
                true,
                "FAILED",
                Instant.parse("2026-07-16T14:00:00Z").atOffset(ZoneOffset.UTC)
        );

        var sourceRows = sourceRepository.findUnprojected(20)
                .filter(row -> coordinates.parentRunId().equals(row.runId()))
                .collectList().block();
        assertThat(sourceRows).isNotNull().hasSize(3);
        assertThat(sourceRows.stream().flatMap(row -> mapper.map(row).stream())
                .map(projection -> projection.draft().eventType()))
                .containsExactlyInAnyOrder(
                        "agent.run.requested",
                        "agent.run.started",
                        "agent.delegation.started",
                        "agent.delegation.failed",
                        "agent.side_effect.failed"
                );

        assertThat(projector.projectBatch(20).block())
                .isEqualTo(new AgentRuntimeAuditProjector.ProjectionResult(3, 5));
        assertThat(agentExpectationCount(coordinates.parentRunId())).isEqualTo(5L);
    }

    @Test
    @Order(5)
    void runtimeLedgerMatchesEveryProjectedAgentSourceWithoutPromotingGlobalBreadth() {
        Instant observedAt = Instant.now().plusSeconds(1);
        AuditRuntimeCompletenessSnapshot snapshot = new AuditRuntimeCompletenessRepository(databaseClient)
                .snapshot(observedAt.minusSeconds(3600), observedAt, observedAt)
                .block();

        assertThat(snapshot).isNotNull();
        assertThat(snapshot.instrumentedEventTypes()).isEqualTo(75);
        assertThat(snapshot.catalogEventTypes()).isEqualTo(75);
        assertThat(snapshot.breadthComplete()).isTrue();
        AuditRuntimeProducerCompleteness agent = snapshot.producers().get("agent-runtime-projection");
        assertThat(agent).isNotNull();
        assertThat(agent.expectedEvents()).isEqualTo(27L);
        assertThat(agent.actualEvents()).isEqualTo(27L);
        assertThat(agent.missingEvents()).isZero();
        assertThat(agent.duplicateEvents()).isZero();
        assertThat(agent.eventTypeMismatches()).isZero();
        assertThat(agent.integrityMismatches()).isZero();
    }

    private static void seedNativeRunStart() throws Exception {
        UUID sessionId = UUID.randomUUID();
        UUID turnId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        OffsetDateTime occurredAt = Instant.parse("2026-07-16T12:00:00Z").atOffset(ZoneOffset.UTC);

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.execute("""
                    INSERT INTO chat_sessions(session_id, user_name, chat_name, created_at, updated_at)
                    VALUES ('%s', 'audit-projection-test', 'Audit projection test', now(), now())
                    """.formatted(sessionId));
            statement.execute("""
                    INSERT INTO chat_messages(id, session_id, role, content, created_at)
                    VALUES ('%s', '%s', 'USER', 'PRIVATE_AI_CONTENT', now())
                    """.formatted(turnId, sessionId));
            statement.execute("""
                    INSERT INTO async_tasks(id, session_id, status, created_at, updated_at)
                    VALUES ('%s', '%s', 'RUNNING', now(), now())
                    """.formatted(taskId, sessionId));
            UUID branchId;
            try (var result = statement.executeQuery(
                    "SELECT agent_default_branch_id('" + sessionId + "')")) {
                assertThat(result.next()).isTrue();
                branchId = result.getObject(1, UUID.class);
            }
            try (PreparedStatement run = connection.prepareStatement("""
                    INSERT INTO agent_runtime_native_runs(
                        run_id, session_id, branch_id, turn_id, task_id,
                        capability_profile, toolset_fingerprint, seed_payload,
                        next_sequence, created_at, updated_at
                    ) VALUES (?, ?, ?, ?, ?, 'AGENT', ?, CAST(? AS jsonb), 1, ?, ?)
                    """)) {
                run.setObject(1, runId);
                run.setObject(2, sessionId);
                run.setObject(3, branchId);
                run.setObject(4, turnId);
                run.setObject(5, taskId);
                run.setString(6, "a".repeat(64));
                run.setString(7, "{\"request\":{\"query\":\"PRIVATE_AI_CONTENT\"}}");
                run.setObject(8, occurredAt);
                run.setObject(9, occurredAt);
                assertThat(run.executeUpdate()).isOne();
            }
            seedOpenTurnJournal(statement, sessionId, branchId, turnId, taskId, runId);
            try (PreparedStatement event = connection.prepareStatement("""
                    INSERT INTO agent_runtime_native_events(
                        event_id, run_id, session_id, branch_id, turn_id, task_id,
                        sequence, event_type, action_safety, outcome_status,
                        payload, provider_usage, created_at
                    ) VALUES (?, ?, ?, ?, ?, ?, 1, 'RUN_STARTED', 'TERMINAL', 'SUCCESS',
                              CAST(? AS jsonb), '{}'::jsonb, ?)
                    """)) {
                event.setObject(1, eventId);
                event.setObject(2, runId);
                event.setObject(3, sessionId);
                event.setObject(4, branchId);
                event.setObject(5, turnId);
                event.setObject(6, taskId);
                event.setString(7, "{\"answer\":\"PRIVATE_AI_CONTENT\"}");
                event.setObject(8, occurredAt);
                assertThat(event.executeUpdate()).isOne();
            }
            connection.commit();
        }
    }

    private static void seedScheduleAndAgentOpsEvents() throws Exception {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            long jobId;
            try (var result = statement.executeQuery("""
                    INSERT INTO scheduled_jobs(name, trigger_type, handler_class, status)
                    VALUES ('audit-projection-job', 'CRON', 'test.Handler', 'PENDING')
                    RETURNING id
                    """)) {
                assertThat(result.next()).isTrue();
                jobId = result.getLong(1);
            }
            long executionId;
            try (var result = statement.executeQuery("""
                    INSERT INTO job_executions(scheduled_job_id, status, started_at)
                    VALUES (%d, 'RUNNING', now())
                    RETURNING id
                    """.formatted(jobId))) {
                assertThat(result.next()).isTrue();
                executionId = result.getLong(1);
            }
            statement.execute("""
                    INSERT INTO schedule_audit_events(
                        scheduled_job_id, job_execution_id, action, actor, source, message, metadata
                    ) VALUES
                        (%d, %d, 'execute', 'система', 'SCHEDULED', 'PRIVATE_SCHEDULE_MESSAGE', 'secret=PRIVATE'),
                        (%d, %d, 'retry_exhausted', 'система', 'RETRY_QUEUE', 'PRIVATE_SCHEDULE_MESSAGE', 'secret=PRIVATE')
                    """.formatted(jobId, executionId, jobId, executionId));

            statement.execute("""
                    INSERT INTO agentops_audit_events(
                        id, project_id, entity_type, entity_id, action, actor, details
                    )
                    SELECT gen_random_uuid(), gen_random_uuid(), 'agentops_run', gen_random_uuid(),
                           action, 'untrusted-legacy-actor',
                           '{"comment":"PRIVATE_AGENTOPS_COMMENT"}'::jsonb
                      FROM unnest(ARRAY[
                          'run_requested', 'run_started', 'run_completed', 'run_failed',
                          'run_cancelled', 'run_timed_out',
                          'delegation_started', 'delegation_completed', 'delegation_failed',
                          'approval_requested', 'approval_approved', 'approval_rejected',
                          'side_effect_completed', 'side_effect_failed'
                      ]) AS action
                    """);

            statement.execute("""
                    INSERT INTO agent_execution_history(
                        id, agent_name, status, input_payload, output_result,
                        summary, error_message, started_at, completed_at, created_at
                    ) VALUES (
                        gen_random_uuid(), 'legacy-test-agent', 'FAILURE',
                        '{"request":"PRIVATE_LEGACY_INPUT"}'::jsonb,
                        '{"answer":"PRIVATE_LEGACY_OUTPUT"}'::jsonb,
                        'PRIVATE_LEGACY_SUMMARY', 'PRIVATE_LEGACY_ERROR',
                        now() - interval '1 minute', now(), now() - interval '1 minute'
                    )
                    """);
        }
    }

    private static DelegationCoordinates seedDurableDelegation() throws Exception {
        return seedDurableDelegation(
                false,
                "SUCCEEDED",
                Instant.parse("2026-07-16T13:00:00Z").atOffset(ZoneOffset.UTC)
        );
    }

    private static DelegationCoordinates seedDurableDelegation(
            boolean durableFirst,
            String terminalStatus,
            OffsetDateTime occurredAt
    ) throws Exception {
        UUID sessionId = UUID.randomUUID();
        UUID turnId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID parentRunId = UUID.randomUUID();
        UUID parentExecutionId = UUID.randomUUID();
        UUID childRunId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        UUID toolCallId = UUID.randomUUID();
        UUID handleId = UUID.randomUUID();
        UUID decisionEventId = UUID.randomUUID();
        UUID observationEventId = UUID.randomUUID();

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.execute("""
                    INSERT INTO chat_sessions(session_id, user_name, chat_name, created_at, updated_at)
                    VALUES ('%s', 'delegation-audit-test', 'Delegation Audit test', now(), now())
                    """.formatted(sessionId));
            statement.execute("""
                    INSERT INTO chat_messages(id, session_id, role, content, created_at)
                    VALUES ('%s', '%s', 'USER', 'PRIVATE_DELEGATION_CONTENT', now())
                    """.formatted(turnId, sessionId));
            statement.execute("""
                    INSERT INTO async_tasks(id, session_id, status, created_at, updated_at)
                    VALUES ('%s', '%s', 'RUNNING', now(), now())
                    """.formatted(taskId, sessionId));
            UUID branchId;
            try (var result = statement.executeQuery(
                    "SELECT agent_default_branch_id('" + sessionId + "')")) {
                assertThat(result.next()).isTrue();
                branchId = result.getObject(1, UUID.class);
            }
            statement.execute("""
                    INSERT INTO agent_runtime_native_runs(
                        run_id, session_id, branch_id, turn_id, task_id,
                        capability_profile, toolset_fingerprint, seed_payload,
                        next_sequence, created_at, updated_at
                    ) VALUES (
                        '%s', '%s', '%s', '%s', '%s', 'AGENT', '%s',
                        '{"correlation":{"executionId":"%s"}}'::jsonb, 3, '%s', '%s'
                    )
                    """.formatted(
                    parentRunId, sessionId, branchId, turnId, taskId, "b".repeat(64),
                    parentExecutionId, occurredAt, occurredAt
            ));
            seedOpenTurnJournal(statement, sessionId, branchId, turnId, taskId, parentRunId);
            if (durableFirst) {
                insertDurableDelegation(
                        statement, handleId, parentExecutionId, childExecutionId,
                        sessionId, branchId, turnId, parentRunId, taskId, childRunId,
                        terminalStatus, occurredAt
                );
            }
            statement.execute("""
                    INSERT INTO agent_runtime_native_events(
                        event_id, run_id, session_id, branch_id, turn_id, task_id,
                        sequence, event_type, action_safety, outcome_status, payload, provider_usage, created_at
                    ) VALUES (
                        '%s', '%s', '%s', '%s', '%s', '%s',
                        1, 'RUN_STARTED', 'TERMINAL', 'SUCCESS', '{}'::jsonb, '{}'::jsonb, '%s'
                    )
                    """.formatted(
                    UUID.randomUUID(), parentRunId, sessionId, branchId, turnId, taskId, occurredAt
            ));
            statement.execute("""
                    INSERT INTO agent_runtime_native_events(
                        event_id, run_id, session_id, branch_id, turn_id, task_id,
                        sequence, event_type, tool_call_id, decision_type, action_safety,
                        idempotency_key, payload, provider_usage, created_at
                    ) VALUES (
                        '%s', '%s', '%s', '%s', '%s', '%s',
                        2, 'DECISION_PENDING', '%s', 'DELEGATE_TASK', 'SIDE_EFFECT',
                        'delegation-audit-test',
                        '{"decision":{"target":"test-case-generator"}}'::jsonb, '{}'::jsonb, '%s'
                    )
                    """.formatted(
                    decisionEventId, parentRunId, sessionId, branchId, turnId, taskId,
                    toolCallId, occurredAt.plusSeconds(1)
            ));
            statement.execute("""
                    INSERT INTO agent_runtime_native_events(
                        event_id, run_id, session_id, branch_id, turn_id, task_id,
                        sequence, event_type, tool_call_id, outcome_status,
                        payload, provider_usage, created_at
                    ) VALUES (
                        '%s', '%s', '%s', '%s', '%s', '%s',
                        3, 'OBSERVATION_COMMITTED', '%s', 'SUCCESS',
                        '{"observation":{"details":{"parentExecutionId":"%s", "childExecutionId":"%s"}}}'::jsonb,
                        '{}'::jsonb, '%s'
                    )
                    """.formatted(
                    observationEventId, parentRunId, sessionId, branchId, turnId, taskId, toolCallId,
                    parentExecutionId, childExecutionId, occurredAt.plusSeconds(2)
            ));
            if (!durableFirst) {
                insertDurableDelegation(
                        statement, handleId, parentExecutionId, childExecutionId,
                        sessionId, branchId, turnId, parentRunId, taskId, childRunId,
                        terminalStatus, occurredAt
                );
            }
            connection.commit();
        }
        return new DelegationCoordinates(
                parentRunId, parentExecutionId, childRunId, childExecutionId
        );
    }

    private static void insertDurableDelegation(
            Statement statement,
            UUID handleId,
            UUID parentExecutionId,
            UUID childExecutionId,
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            UUID parentRunId,
            UUID taskId,
            UUID childRunId,
            String terminalStatus,
            OffsetDateTime occurredAt
    ) throws Exception {
        statement.execute("""
                INSERT INTO agent_async_delegations(
                    handle_id, parent_execution_id, child_execution_id, session_id,
                    branch_id, turn_id, parent_message_id, parent_run_id, task_id,
                    child_run_id, target, status, completed_at, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', '%s', '%s', '%s',
                    '%s', 'test-case-generator', '%s', '%s', '%s', '%s'
                )
                """.formatted(
                handleId, parentExecutionId, childExecutionId, sessionId, branchId, turnId,
                turnId, parentRunId, taskId, childRunId, terminalStatus,
                occurredAt.plusSeconds(3), occurredAt, occurredAt.plusSeconds(3)
        ));
    }

    private static void seedOpenTurnJournal(
            Statement statement,
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            UUID taskId,
            UUID runId
    ) throws Exception {
        UUID journalId = UUID.randomUUID();
        UUID commandId = UUID.randomUUID();
        UUID acceptedEventId = UUID.randomUUID();
        OffsetDateTime acceptedAt = OffsetDateTime.now(ZoneOffset.UTC);
        statement.execute("""
                INSERT INTO turn_journal_heads(
                    journal_id, command_id, session_id, branch_id, turn_id,
                    task_id, runtime_run_id, owner_user_id, next_sequence
                )
                SELECT '%s', '%s', '%s', '%s', '%s', '%s', '%s', session.user_name, 1
                  FROM chat_sessions session
                 WHERE session.session_id = '%s'
                """.formatted(
                journalId, commandId, sessionId, branchId, turnId, taskId, runId, sessionId
        ));
        statement.execute("""
                INSERT INTO turn_journal_events(
                    event_id, journal_id, command_id, sequence, idempotency_key,
                    event_kind, session_id, branch_id, turn_id, task_id, runtime_run_id,
                    visibility, terminal, envelope_json, occurred_at
                ) VALUES (
                    '%s', '%s', '%s', 0, 'audit-projection-turn-accepted',
                    'TURN_ACCEPTED', '%s', '%s', '%s', '%s', '%s',
                    'PUBLIC', FALSE,
                    jsonb_build_object(
                        'schemaVersion', 1,
                        'eventId', '%s',
                        'journalId', '%s',
                        'commandId', '%s',
                        'sequence', 0,
                        'idempotencyKey', 'audit-projection-turn-accepted',
                        'kind', 'TURN_ACCEPTED',
                        'sessionId', '%s',
                        'branchId', '%s',
                        'turnId', '%s',
                        'taskId', '%s',
                        'runtimeRunId', '%s',
                        'visibility', 'PUBLIC',
                        'terminal', FALSE,
                        'occurredAt', '%s',
                        'payload', '{}'::jsonb
                    ),
                    '%s'
                )
                """.formatted(
                acceptedEventId, journalId, commandId,
                sessionId, branchId, turnId, taskId, runId,
                acceptedEventId, journalId, commandId,
                sessionId, branchId, turnId, taskId, runId,
                acceptedAt, acceptedAt
        ));
    }

    private static long scalar(String sql) {
        Number value = databaseClient.sql(sql)
                .map((row, metadata) -> row.get(0, Number.class))
                .one().block();
        return value == null ? 0 : value.longValue();
    }

    private static long agentExpectationCount(UUID runId) {
        return scalar("""
                SELECT count(*)
                  FROM audit_source_expectations expectation
                  JOIN agent_runtime_native_events source_event
                    ON source_event.event_id::TEXT = expectation.source_record_id
                 WHERE expectation.producer_id = 'agent-runtime-projection'
                   AND expectation.source_system = 'agent-runtime'
                   AND expectation.source_record_type = 'agent_runtime_native_events'
                   AND source_event.run_id = '%s'
                """.formatted(runId));
    }

    private static String text(String sql) {
        return databaseClient.sql(sql)
                .map((row, metadata) -> row.get(0, String.class))
                .one().block();
    }

    private record DelegationCoordinates(
            UUID parentRunId,
            UUID parentExecutionId,
            UUID childRunId,
            UUID childExecutionId
    ) {
    }
}
