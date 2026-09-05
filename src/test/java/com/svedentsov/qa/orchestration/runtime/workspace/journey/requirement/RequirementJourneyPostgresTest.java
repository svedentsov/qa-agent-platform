package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.spi.ConnectionFactories;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Testcontainers
class RequirementJourneyPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final RequirementJourneyCodec codec = new RequirementJourneyCodec(mapper);
    private final Scope scope = RequirementJourneyTestFixtures.scope();

    @Test
    void clarificationApprovalExactPublicationAndServerReceiptAreDurable() throws Exception {
        UUID boardId = UUID.randomUUID();
        UUID workspaceId = UUID.randomUUID();
        PrepareCommand command = RequirementJourneyTestFixtures.readyCommand(
                workspaceId, UUID.randomUUID(), UUID.randomUUID());
        RequirementJourneyTestFixtures.Prepared prepared = RequirementJourneyTestFixtures.prepared(command);

        try (Connection connection = connection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            apply(connection, "V300__Create_agent_runtime_task_board.sql");
            apply(connection, "V315__Create_agent_task_workspaces.sql");
            apply(connection, "V316__Add_agent_task_workspace_routes.sql");
            apply(connection, "V341__Fence_agent_runtime_task_leases.sql");
            apply(connection, "V358__Version_workspace_route_definitions.sql");
            apply(connection, "V359__Create_durable_workspace_execution.sql");
            apply(connection, "V363__Create_requirement_to_tests_journey.sql");
            apply(connection, "V375__Bind_qa_assistant_to_workspace_execution.sql");
            apply(connection, "V379__Bind_j1_verified_context_and_change_set_approval.sql");
            assertApprovalHashesIgnoreSessionTimeZone(connection);
            seedWorkspace(connection, boardId, workspaceId);
        }

        int contenders = 12;
        ExecutorService executor = Executors.newFixedThreadPool(contenders);
        CountDownLatch ready = new CountDownLatch(contenders);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<PreparationRow>> futures = new ArrayList<>();
            for (int index = 0; index < contenders; index++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    try (Connection connection = connection()) {
                        return prepare(connection, command, prepared.encoded());
                    }
                }));
            }
            ready.await();
            start.countDown();
            List<PreparationRow> results = new ArrayList<>();
            for (Future<PreparationRow> future : futures) {
                results.add(future.get());
            }
            assertThat(results).extracting(PreparationRow::journeyId).containsOnly(command.journeyId());
            assertThat(results).extracting(PreparationRow::state)
                    .containsOnly(JourneyState.READY_FOR_APPROVAL.name());
            assertThat(results.stream().filter(PreparationRow::createdNew).count()).isEqualTo(1);
            assertThat(results).allSatisfy(result -> {
                assertThat(result.changeSetId()).isEqualTo(command.changeSetId());
                assertThat(result.changeSetHash()).isEqualTo(prepared.encoded().changeSet().digest());
            });
        } finally {
            executor.shutdownNow();
        }

        try (Connection connection = connection()) {
            assertThat(count(connection, "agent_requirement_journeys")).isEqualTo(1);
            assertThat(count(connection, "agent_requirement_change_sets")).isEqualTo(1);
            PostgresRequirementJourneyRepository repository =
                    new PostgresRequirementJourneyRepository(databaseClient(), mapper);
            PreparedChangeSetSnapshot snapshot = repository.findPreparedChangeSet(
                    workspaceId, command.journeyId(), command.changeSetId(), command.scope())
                    .block();
            assertThat(snapshot).isNotNull();
            assertThat(snapshot.changeSet()).isEqualTo(prepared.decision().changeSet());
            assertThat(snapshot.changeSetHash()).isEqualTo(prepared.encoded().changeSet().digest());
            assertThat(snapshot.candidates()).isEqualTo(command.candidates());
            assertThat(snapshot.candidatesHash()).isEqualTo(
                    prepared.encoded().candidates().digest());
            Scope wrongScope = new Scope(
                    command.scope().tenantId(), UUID.randomUUID(), command.scope().sessionId());
            assertThat(repository.findPreparedChangeSet(
                    workspaceId, command.journeyId(), command.changeSetId(), wrongScope).block())
                    .isNull();
            PrepareCommand changed = copy(command, command.journeyId(), command.changeSetId(),
                    command.requestKey(), "another-user", command.requirement());
            PreparationDecision changedDecision = new RequirementJourneyPolicy().evaluate(changed);
            RequirementJourneyCodec.EncodedPreparation changedEncoded = codec.encodePreparation(
                    changed, changedDecision);
            assertSqlState(() -> prepare(connection, changed, changedEncoded), "23505");

            PrepareCommand ambiguous = ambiguous(command);
            PreparationDecision ambiguousDecision = new RequirementJourneyPolicy().evaluate(ambiguous);
            assertThat(ambiguousDecision.state()).isEqualTo(JourneyState.NEEDS_CLARIFICATION);
            PreparationRow ambiguousRow = prepare(
                    connection, ambiguous, codec.encodePreparation(ambiguous, ambiguousDecision));
            assertThat(ambiguousRow.state()).isEqualTo(JourneyState.NEEDS_CLARIFICATION.name());
            assertThat(ambiguousRow.changeSetId()).isNull();
            assertThat(ambiguousRow.changeSetHash()).isNull();
            assertThat(count(connection, "agent_requirement_change_sets")).isEqualTo(1);
        }

        ChangeSet changeSet = prepared.decision().changeSet();
        String changeSetHash = prepared.encoded().changeSet().digest();
        AtomicReference<RequestIdentity> actor = new AtomicReference<>(identity("requester"));
        SecurityContextAccessor identities = mock(SecurityContextAccessor.class);
        when(identities.getCurrentTrustedIdentity())
                .thenAnswer(ignored -> Mono.defer(() -> Mono.just(actor.get())));
        RequirementChangeSetApprovalWorkflow workflow =
                new RequirementChangeSetApprovalWorkflow(databaseClient(), identities);
        UUID approvalId = UUID.randomUUID();
        RequirementChangeSetApprovalWorkflow.RequestCommand approvalRequest =
                new RequirementChangeSetApprovalWorkflow.RequestCommand(
                        approvalId, workspaceId, command.journeyId(), changeSet.changeSetId(),
                        changeSetHash, command.scope(), "j1-approval-request-exact");
        RequirementChangeSetApprovalWorkflow.ApprovalView requested =
                workflow.request(approvalRequest).block();
        RequirementChangeSetApprovalWorkflow.ApprovalView requestReplay =
                workflow.request(approvalRequest).block();
        assertThat(requestReplay.approvalId()).isEqualTo(requested.approvalId());
        assertThat(requestReplay.requestedAt()).isEqualTo(requested.requestedAt());
        assertThat(requestReplay.expiresAt()).isEqualTo(requested.expiresAt());
        RequirementChangeSetApprovalWorkflow.DecisionCommand approvalDecision =
                new RequirementChangeSetApprovalWorkflow.DecisionCommand(
                        UUID.randomUUID(), approvalId,
                        RequirementChangeSetApprovalWorkflow.Decision.APPROVED,
                        "Exact prepared change set reviewed", "j1-approval-decision-exact");
        assertThatThrownBy(() -> workflow.decide(approvalDecision).block())
                .hasMessageContaining("forbidden");
        actor.set(identity("reviewer"));
        RequirementChangeSetApprovalWorkflow.ApprovalView decided =
                workflow.decide(approvalDecision).block();
        RequirementChangeSetApprovalWorkflow.ApprovalView decisionReplay =
                workflow.decide(approvalDecision).block();
        assertThat(decisionReplay.decisionId()).isEqualTo(decided.decisionId());
        assertThat(decisionReplay.decisionHash()).isEqualTo(decided.decisionHash());
        assertThat(decisionReplay.decidedAt()).isEqualTo(decided.decidedAt());
        actor.set(identity("requester"));
        UUID renewedApprovalId = UUID.randomUUID();
        RequirementChangeSetApprovalWorkflow.ApprovalView renewed = workflow.request(
                new RequirementChangeSetApprovalWorkflow.RequestCommand(
                        renewedApprovalId, workspaceId, command.journeyId(),
                        changeSet.changeSetId(), changeSetHash, command.scope(),
                        "j1-approval-request-renewed-key")).block();
        assertThat(renewed.approvalId()).isEqualTo(renewedApprovalId);
        assertThat(renewed.changeSetId()).isEqualTo(decided.changeSetId());
        assertThat(renewed.changeSetHash()).isEqualTo(decided.changeSetHash());
        ServerApprovalClaim claim = workflow.approvedClaim(approvalId).block();
        assertThat(claim).isNotNull();
        VerifiedServerApproval verified = workflow.verify(claim).block();
        assertThat(verified).isNotNull();
        ServerApprovalClaim reboundClaim = new ServerApprovalClaim(
                claim.approvalId(), claim.workspaceId(), claim.journeyId(), claim.changeSetId(),
                "9".repeat(64), claim.scope(), claim.authorityId(), claim.approvedBy(),
                claim.approvalTokenHash(), claim.approvedAt(), claim.expiresAt());
        assertThat(workflow.verify(reboundClaim).block()).isNull();
        RequirementJourneyCodec.EncodedPayload approvalPayload = codec.encodeApproval(verified);
        try (Connection connection = connection()) {
            ApprovalRow accepted = approve(connection, approvalPayload);
            assertThat(accepted.approvalId()).isEqualTo(claim.approvalId());
            assertThat(accepted.acceptedNew()).isTrue();
            assertThat(accepted.state()).isEqualTo(JourneyState.APPROVED.name());
            assertThat(approve(connection, approvalPayload).acceptedNew()).isFalse();

            ServerApprovalClaim differentClaim = new ServerApprovalClaim(
                    UUID.randomUUID(), claim.workspaceId(), claim.journeyId(), claim.changeSetId(),
                    claim.changeSetHash(), claim.scope(), claim.authorityId(), claim.approvedBy(),
                    "4".repeat(64), claim.approvedAt(), claim.expiresAt());
            RequirementJourneyCodec.EncodedPayload differentApproval = codec.encodeApproval(
                    new VerifiedServerApproval(
                            differentClaim, "approval-verifier", "5".repeat(64), Instant.now()));
            assertSqlState(() -> approve(connection, differentApproval), "23505");
        }

        PublicationCommand publication = RequirementJourneyTestFixtures.publicationCommand(
                command, changeSet, changeSetHash);
        RequirementJourneyCodec.EncodedPublication publicationPayload = codec.encodePublication(publication);
        PublicationClaimRow publicationClaim;
        try (Connection connection = connection()) {
            publicationClaim = claimPublication(connection, publication, publicationPayload);
            assertThat(publicationClaim.status()).isEqualTo(PublicationClaimStatus.CLAIMED.name());
            assertThat(publicationClaim.claimToken()).isNotNull();
            PublicationClaimRow busy = claimPublication(connection, publication, publicationPayload);
            assertThat(busy.status()).isEqualTo(PublicationClaimStatus.BUSY.name());
            assertThat(count(connection, "agent_requirement_tms_publication_receipts")).isZero();
        }

        TmsServerConfirmation validConfirmation = confirmation(publicationPayload.request());
        TmsServerConfirmation wrongCases = new TmsServerConfirmation(
                UUID.randomUUID(), validConfirmation.publicationId(), validConfirmation.workspaceId(),
                validConfirmation.journeyId(), validConfirmation.changeSetId(),
                validConfirmation.idempotencyKey(), validConfirmation.requestHash(),
                "tms-server", "wrong-receipt",
                List.of(new PublishedCaseConfirmation(
                        UUID.randomUUID(), ChangeAction.CREATE, "TMS-WRONG", "1")),
                Instant.now());
        try (Connection connection = connection()) {
            assertSqlState(() -> confirm(
                    connection, publicationClaim.claimToken(), codec.encodeConfirmation(wrongCases)), "P4112");
            assertThat(count(connection, "agent_requirement_tms_publication_receipts")).isZero();
        }

        RequirementJourneyCodec.EncodedPayload confirmationPayload = codec.encodeConfirmation(validConfirmation);
        try (Connection connection = connection()) {
            ConfirmationRow confirmed = confirm(
                    connection, publicationClaim.claimToken(), confirmationPayload);
            assertThat(confirmed.receiptId()).isEqualTo(validConfirmation.receiptId());
            assertThat(confirmed.acceptedNew()).isTrue();
            PublicationReceipt stored = codec.decodeReceipt(confirmed.confirmationJson());
            assertThat(stored.serverReceiptId()).isEqualTo(validConfirmation.serverReceiptId());
            assertThat(confirm(connection, publicationClaim.claimToken(), confirmationPayload).acceptedNew())
                    .isFalse();

            TmsServerConfirmation changed = new TmsServerConfirmation(
                    UUID.randomUUID(), validConfirmation.publicationId(), validConfirmation.workspaceId(),
                    validConfirmation.journeyId(), validConfirmation.changeSetId(),
                    validConfirmation.idempotencyKey(), validConfirmation.requestHash(),
                    "tms-server", "changed-receipt", validConfirmation.publishedCases(), Instant.now());
            assertSqlState(() -> confirm(
                    connection, publicationClaim.claimToken(), codec.encodeConfirmation(changed)), "23505");

            PublicationClaimRow replay = claimPublication(connection, publication, publicationPayload);
            assertThat(replay.status()).isEqualTo(PublicationClaimStatus.CONFIRMED.name());
            assertThat(codec.decodeReceipt(replay.confirmationJson()).receiptId())
                    .isEqualTo(validConfirmation.receiptId());
            assertThat(latestState(connection, command.journeyId())).isEqualTo("PUBLISHED");

            assertSqlState(() -> execute(connection,
                    "UPDATE agent_requirement_change_sets SET change_set_json = '{}' WHERE id = '"
                            + changeSet.changeSetId() + "'"), "23514");
            assertSqlState(() -> execute(connection,
                    "DELETE FROM agent_requirement_tms_publication_receipts WHERE receipt_id = '"
                            + validConfirmation.receiptId() + "'"), "23514");
        }
    }

    private PreparationRow prepare(
            Connection connection,
            PrepareCommand command,
            RequirementJourneyCodec.EncodedPreparation encoded
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT journey_id, journey_state, created_new, change_set_id, change_set_hash
                FROM prepare_agent_requirement_journey(?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, command.journeyId());
            statement.setObject(2, command.workspaceId());
            statement.setString(3, command.requestKey());
            statement.setString(4, encoded.payload().digest());
            statement.setString(5, encoded.payload().json());
            statement.setString(6, command.scope().tenantId());
            statement.setObject(7, command.scope().projectId());
            statement.setObject(8, command.scope().sessionId());
            statement.setString(9, command.createdBy());
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new PreparationRow(
                        result.getObject(1, UUID.class), result.getString(2), result.getBoolean(3),
                        result.getObject(4, UUID.class), result.getString(5));
            }
        }
    }

    private ApprovalRow approve(
            Connection connection,
            RequirementJourneyCodec.EncodedPayload approval
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT approval_id, accepted_new, journey_state
                FROM approve_agent_requirement_change_set(?, ?)
                """)) {
            statement.setString(1, approval.digest());
            statement.setString(2, approval.json());
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new ApprovalRow(
                        result.getObject(1, UUID.class), result.getBoolean(2), result.getString(3));
            }
        }
    }

    private PublicationClaimRow claimPublication(
            Connection connection,
            PublicationCommand command,
            RequirementJourneyCodec.EncodedPublication encoded
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT publication_id, claim_status, claim_token, confirmation_json
                FROM claim_agent_requirement_tms_publication(
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?
                )
                """)) {
            statement.setObject(1, command.publicationId());
            statement.setObject(2, command.workspaceId());
            statement.setObject(3, command.journeyId());
            statement.setObject(4, command.changeSet().changeSetId());
            statement.setString(5, command.idempotencyKey());
            statement.setString(6, encoded.payload().digest());
            statement.setString(7, encoded.payload().json());
            statement.setString(8, command.scope().tenantId());
            statement.setObject(9, command.scope().projectId());
            statement.setObject(10, command.scope().sessionId());
            statement.setString(11, command.claimOwner());
            statement.setInt(12, Math.toIntExact(command.claimTtl().toSeconds()));
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new PublicationClaimRow(
                        result.getObject(1, UUID.class), result.getString(2),
                        result.getObject(3, UUID.class), result.getString(4));
            }
        }
    }

    private ConfirmationRow confirm(
            Connection connection,
            UUID claimToken,
            RequirementJourneyCodec.EncodedPayload confirmation
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT receipt_id, accepted_new, confirmation_json
                FROM confirm_agent_requirement_tms_publication(?, ?, ?)
                """)) {
            statement.setObject(1, claimToken);
            statement.setString(2, confirmation.digest());
            statement.setString(3, confirmation.json());
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new ConfirmationRow(
                        result.getObject(1, UUID.class), result.getBoolean(2), result.getString(3));
            }
        }
    }

    private TmsServerConfirmation confirmation(PublicationRequest request) {
        List<PublishedCaseConfirmation> cases = request.operations().stream()
                .map(operation -> new PublishedCaseConfirmation(
                        operation.candidateCaseId(), operation.action(),
                        "TMS-" + operation.candidateCaseId().toString().substring(0, 8), "1"))
                .toList();
        return new TmsServerConfirmation(
                UUID.randomUUID(), request.publicationId(), request.workspaceId(), request.journeyId(),
                request.changeSetId(), request.idempotencyKey(), request.requestHash(),
                "tms-server", "receipt-" + UUID.randomUUID(), cases, Instant.now());
    }

    private PrepareCommand ambiguous(PrepareCommand source) {
        Requirement requirement = new Requirement(
                source.requirement().requirementId(), source.requirement().title(),
                source.requirement().statement(), source.requirement().acceptanceCriteria(),
                source.requirement().businessRules(),
                List.of("Как обрабатывать ответ платёжного шлюза с неизвестным состоянием?"),
                source.requirement().sourceReferences());
        return copy(source, UUID.randomUUID(), UUID.randomUUID(),
                "prepare-ambiguous", source.createdBy(), requirement);
    }

    private PrepareCommand copy(
            PrepareCommand source,
            UUID journeyId,
            UUID changeSetId,
            String requestKey,
            String createdBy,
            Requirement requirement
    ) {
        return new PrepareCommand(
                journeyId, changeSetId, source.workspaceId(), requestKey, source.scope(),
                requirement, source.risks(), source.plan(), source.candidates(),
                source.duplicateScan(), source.qualityReviews(), createdBy);
    }

    private void seedWorkspace(Connection connection, UUID boardId, UUID workspaceId) throws SQLException {
        try (PreparedStatement board = connection.prepareStatement("""
                INSERT INTO agent_runtime_task_boards(
                    id, tenant_id, project_id, workspace_id, session_id, name
                ) VALUES (?, ?, ?, ?, ?, 'ORCH-411')
                """)) {
            board.setObject(1, boardId);
            board.setString(2, scope.tenantId());
            board.setObject(3, scope.projectId());
            board.setString(4, workspaceId.toString());
            board.setObject(5, scope.sessionId());
            board.executeUpdate();
        }
        try (PreparedStatement workspace = connection.prepareStatement("""
                INSERT INTO agent_task_workspaces(
                    id, task_board_id, task_title, status, repo_root, worktree_path,
                    base_ref, branch_name, runtime_mode_id, runtime_mode_fingerprint,
                    runtime_profile_status, runtime_profile_json, created_by,
                    cleanup_required, warnings_json
                ) VALUES (?, ?, 'ORCH-411', 'READY', '/repo', '/repo/worktree',
                          'main', 'local-operator/orch-411', 'AGENT_DEFAULT', 'mode-test',
                          'FROZEN', '{}', 'qa-user', FALSE, '[]')
                """)) {
            workspace.setObject(1, workspaceId);
            workspace.setObject(2, boardId);
            workspace.executeUpdate();
        }
    }

    private String latestState(Connection connection, UUID journeyId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT state FROM agent_requirement_journey_events
                WHERE journey_id = ? ORDER BY sequence_no DESC LIMIT 1
                """)) {
            statement.setObject(1, journeyId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getString(1);
            }
        }
    }

    private int count(Connection connection, String table) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
            assertThat(result.next()).isTrue();
            return result.getInt(1);
        }
    }

    private void assertSqlState(SqlOperation operation, String state) {
        assertThatThrownBy(operation::run)
                .isInstanceOf(SQLException.class)
                .extracting(error -> ((SQLException) error).getSQLState())
                .isEqualTo(state);
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private DatabaseClient databaseClient() {
        String url = "r2dbc:postgresql://" + postgres.getUsername() + ":" + postgres.getPassword()
                + "@" + postgres.getHost() + ":"
                + postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)
                + "/" + postgres.getDatabaseName();
        return DatabaseClient.create(ConnectionFactories.get(url));
    }

    private RequestIdentity identity(String id) {
        return RequestIdentity.authenticated(
                id, id, List.of("QA_LEAD"), List.of("ORCHESTRATION_APPROVE"),
                List.of(scope.projectId().toString()), List.of(scope.tenantId()));
    }

    private void assertApprovalHashesIgnoreSessionTimeZone(Connection connection) throws SQLException {
        String requestUtc = approvalHashAtTimeZone(connection, "UTC", true);
        String requestMoscow = approvalHashAtTimeZone(connection, "Europe/Moscow", true);
        String decisionUtc = approvalHashAtTimeZone(connection, "UTC", false);
        String decisionMoscow = approvalHashAtTimeZone(connection, "Europe/Moscow", false);
        assertThat(requestUtc).isEqualTo(requestMoscow);
        assertThat(decisionUtc).isEqualTo(decisionMoscow);
    }

    private String approvalHashAtTimeZone(
            Connection connection,
            String timeZone,
            boolean request
    ) throws SQLException {
        execute(connection, "SET TIME ZONE '" + timeZone + "'");
        String sql = request ? """
                SELECT requirement_change_set_approval_request_hash(
                    '00000000-0000-0000-0000-000000000101',
                    '00000000-0000-0000-0000-000000000102',
                    '00000000-0000-0000-0000-000000000103',
                    '00000000-0000-0000-0000-000000000104',
                    repeat('a', 64), 'tenant-a',
                    '00000000-0000-0000-0000-000000000105',
                    '00000000-0000-0000-0000-000000000106',
                    'requester', 'request-key',
                    '2026-07-12T10:15:30.123456Z'::timestamptz,
                    '2026-07-12T10:45:30.123456Z'::timestamptz)
                """ : """
                SELECT requirement_change_set_approval_decision_hash(
                    '00000000-0000-0000-0000-000000000107',
                    '00000000-0000-0000-0000-000000000101',
                    repeat('b', 64), 'APPROVED', 'reviewer', repeat('c', 64),
                    'decision-key', '2026-07-12T10:20:30.654321Z'::timestamptz)
                """;
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private void apply(Connection connection, String migration) throws SQLException {
        for (String statement : splitStatements(resource(migration))) {
            execute(connection, statement);
        }
    }

    private String resource(String migration) {
        String path = "/db/migration/" + migration;
        try (InputStream stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).as(path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot read migration " + path, error);
        }
    }

    private void execute(Connection connection, String sql) throws SQLException {
        if (sql == null || sql.isBlank()) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private List<String> splitStatements(String sql) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean dollarQuoted = false;
        boolean singleQuoted = false;
        for (int index = 0; index < sql.length(); index++) {
            if (!singleQuoted && index + 1 < sql.length()
                    && sql.charAt(index) == '$' && sql.charAt(index + 1) == '$') {
                dollarQuoted = !dollarQuoted;
                current.append("$$");
                index++;
                continue;
            }
            char character = sql.charAt(index);
            if (!dollarQuoted && character == '\'') {
                current.append(character);
                if (singleQuoted && index + 1 < sql.length() && sql.charAt(index + 1) == '\'') {
                    current.append('\'');
                    index++;
                    continue;
                }
                singleQuoted = !singleQuoted;
                continue;
            }
            if (character == ';' && !dollarQuoted && !singleQuoted) {
                statements.add(current.toString());
                current.setLength(0);
                continue;
            }
            current.append(character);
        }
        if (!current.isEmpty()) {
            statements.add(current.toString());
        }
        return statements;
    }

    @FunctionalInterface
    private interface SqlOperation {
        void run() throws SQLException;
    }

    private record PreparationRow(
            UUID journeyId,
            String state,
            boolean createdNew,
            UUID changeSetId,
            String changeSetHash
    ) {
    }

    private record ApprovalRow(UUID approvalId, boolean acceptedNew, String state) {
    }

    private record PublicationClaimRow(
            UUID publicationId,
            String status,
            UUID claimToken,
            String confirmationJson
    ) {
    }

    private record ConfirmationRow(UUID receiptId, boolean acceptedNew, String confirmationJson) {
    }
}
