package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;

/** Durable independent approval and resume boundary for one exact J2 CI run. */
@Component
public final class RegressionCiApprovalCoordinator implements RegressionCiApprovalVerifierPort {

    public static final String FLOW_ID = "j2.regression-ci";

    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;
    private final SecurityContextAccessor securityContextAccessor;

    public RegressionCiApprovalCoordinator(
            DatabaseClient databaseClient,
            ObjectMapper objectMapper,
            SecurityContextAccessor securityContextAccessor
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.securityContextAccessor = Objects.requireNonNull(
                securityContextAccessor, "securityContextAccessor");
    }

    public Mono<Registration> register(RegistrationCommand command) {
        RegistrationCommand value = Objects.requireNonNull(command, "command");
        CiApprovalTarget target = value.target();
        return databaseClient.sql("""
                        SELECT * FROM register_workspace_regression_ci_approval(
                            :workspaceId, :runId, :ciStepId, :ciRequestId, :journeyId,
                            :scopeHash, :assessmentHash, :configurationHash,
                            :targetHash, :idempotencyKey
                        )
                        """)
                .bind("workspaceId", value.workspaceId())
                .bind("runId", value.runId())
                .bind("ciStepId", target.ciStepId())
                .bind("ciRequestId", target.ciRequestId())
                .bind("journeyId", target.journeyId())
                .bind("scopeHash", target.scopeHash())
                .bind("assessmentHash", target.assessmentHash())
                .bind("configurationHash", target.ciConfigurationHash())
                .bind("targetHash", target.targetHash())
                .bind("idempotencyKey", target.ciIdempotencyKey())
                .map((row, metadata) -> new Registration(
                        required(row, "pause_id", UUID.class),
                        required(row, "approval_id", UUID.class),
                        required(row, "plan_step_id", UUID.class),
                        required(row, "plan_task_id", UUID.class),
                        required(row, "ci_step_id", UUID.class),
                        required(row, "ci_task_id", UUID.class),
                        hash(required(row, "target_hash", String.class), "targetHash"),
                        required(row, "expires_at", Instant.class),
                        Boolean.TRUE.equals(row.get("created_new", Boolean.class))))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J2_CI_APPROVAL_PAUSE_NOT_REGISTERED")));
    }

    public Mono<PauseView> find(UUID pauseId) {
        if (pauseId == null) return Mono.empty();
        return databaseClient.sql("""
                        SELECT pause.pause_id, pause.workspace_id, pause.run_id,
                               pause.plan_step_id, pause.plan_task_id,
                               pause.ci_step_id, pause.ci_task_id, pause.ci_request_id,
                               pause.ci_idempotency_key, pause.journey_id, pause.scope_hash,
                               pause.assessment_hash, pause.plan_hash,
                               pause.selected_test_set_hash, pause.ci_configuration_hash,
                               pause.target_hash, pause.ordered_test_ids_json,
                               pause.requested_by, request.approval_id,
                               request.requested_at, request.expires_at,
                               task.status AS task_status,
                               decision.decision, decision.decided_by, decision.decided_at,
                               resume.resume_id, clock_timestamp() AS database_now,
                               CASE
                                 WHEN decision.decision = 'APPROVED'
                                      AND request.expires_at > clock_timestamp() THEN 'APPROVED'
                                 WHEN decision.decision = 'REJECTED' THEN 'REJECTED'
                                 WHEN request.expires_at <= clock_timestamp() THEN 'EXPIRED'
                                 ELSE 'PENDING'
                               END AS approval_state
                        FROM agent_workspace_regression_ci_approval_pauses pause
                        JOIN LATERAL (
                            SELECT link.sequence_no, link.linked_at, link.link_hash, approval.*
                            FROM agent_workspace_regression_ci_pause_approval_links link
                            JOIN agent_workspace_regression_ci_approval_requests approval
                              ON approval.approval_id = link.approval_id
                            WHERE link.pause_id = pause.pause_id
                            ORDER BY link.sequence_no DESC LIMIT 1
                        ) request ON TRUE
                        JOIN agent_runtime_tasks task ON task.id = pause.ci_task_id
                        LEFT JOIN agent_workspace_regression_ci_approval_decisions decision
                          ON decision.approval_id = request.approval_id
                        LEFT JOIN agent_workspace_regression_ci_resume_events resume
                          ON resume.pause_id = pause.pause_id
                        WHERE pause.pause_id = :pauseId
                          AND request.request_hash = workspace_regression_ci_approval_request_hash(
                              request.approval_id, request.pause_id, request.target_hash,
                              request.requested_by, request.idempotency_key,
                              request.requested_at, request.expires_at)
                          AND request.link_hash = workspace_regression_ci_pause_link_hash(
                              pause.pause_id, request.sequence_no,
                              request.approval_id, request.linked_at)
                          AND request.target_hash = workspace_regression_ci_approval_target_hash(
                              request.scope_hash, request.workspace_id, request.journey_id,
                              request.ci_step_id, request.ci_request_id,
                              request.ci_idempotency_key, request.assessment_hash,
                              request.plan_hash, request.selected_test_set_hash,
                              request.ci_configuration_hash)
                          AND (decision.decision_id IS NULL OR (
                              decision.target_hash = request.target_hash
                              AND decision.assessment_hash = request.assessment_hash
                              AND decision.evidence_content_hash = request.target_hash
                              AND decision.approval_hash = workspace_regression_ci_claim_approval_hash(
                                  decision.approval_id, decision.target_hash,
                                  decision.authority_id, decision.decided_by,
                                  decision.approval_token_hash, decision.decided_at,
                                  request.expires_at, decision.evidence_id,
                                  decision.evidence_content_hash, decision.evidence_source)))
                        """)
                .bind("pauseId", pauseId)
                .map((row, metadata) -> view(row))
                .one();
    }

    public Mono<PauseView> findByAssistantRun(
            UUID assistantRunId,
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId
    ) {
        if (assistantRunId == null || workspaceId == null || projectId == null || sessionId == null) {
            return Mono.empty();
        }
        return databaseClient.sql("""
                        SELECT pause.pause_id
                        FROM agent_workspace_regression_ci_approval_pauses pause
                        JOIN agent_qa_assistant_run_bindings binding
                          ON binding.workspace_run_id = pause.run_id
                        WHERE binding.assistant_run_id = :assistantRunId
                          AND binding.workspace_id = :workspaceId
                          AND binding.tenant_id = :tenantId
                          AND binding.project_id = :projectId
                          AND binding.session_id = :sessionId
                          AND pause.workspace_id = :workspaceId
                        """)
                .bind("assistantRunId", assistantRunId)
                .bind("workspaceId", workspaceId)
                .bind("tenantId", token(tenantId, "tenantId", 120))
                .bind("projectId", projectId)
                .bind("sessionId", sessionId)
                .map((row, metadata) -> required(row, "pause_id", UUID.class))
                .one()
                .flatMap(this::find);
    }

    public Mono<Boolean> belongsToScope(
            UUID pauseId,
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId
    ) {
        return databaseClient.sql("""
                        SELECT EXISTS(
                            SELECT 1
                            FROM agent_workspace_regression_ci_approval_pauses pause
                            JOIN agent_qa_assistant_run_bindings binding
                              ON binding.workspace_run_id = pause.run_id
                            WHERE pause.pause_id = :pauseId
                              AND pause.workspace_id = :workspaceId
                              AND binding.workspace_id = :workspaceId
                              AND binding.tenant_id = :tenantId
                              AND binding.project_id = :projectId
                              AND binding.session_id = :sessionId
                        ) AS exact_scope
                        """)
                .bind("pauseId", Objects.requireNonNull(pauseId, "pauseId"))
                .bind("workspaceId", Objects.requireNonNull(workspaceId, "workspaceId"))
                .bind("tenantId", token(tenantId, "tenantId", 120))
                .bind("projectId", Objects.requireNonNull(projectId, "projectId"))
                .bind("sessionId", Objects.requireNonNull(sessionId, "sessionId"))
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("exact_scope", Boolean.class)))
                .one()
                .defaultIfEmpty(false);
    }

    public Mono<WaitResult> waitForApproval(WaitCommand command) {
        WaitCommand value = Objects.requireNonNull(command, "command");
        return databaseClient.sql("""
                        SELECT * FROM wait_workspace_regression_ci_approval(
                            :pauseId, :ciTaskId, :workerId, :fencingToken
                        )
                        """)
                .bind("pauseId", value.pauseId())
                .bind("ciTaskId", value.ciTaskId())
                .bind("workerId", value.workerId())
                .bind("fencingToken", value.fencingToken())
                .map((row, metadata) -> new WaitResult(
                        required(row, "task_status", String.class),
                        required(row, "approval_id", UUID.class),
                        required(row, "approval_state", String.class),
                        required(row, "expires_at", Instant.class),
                        hash(required(row, "target_hash", String.class), "targetHash")))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J2_CI_APPROVAL_WAIT_TRANSITION_MISSING")))
                .flatMap(result -> resumeApprovedWait(value.pauseId(), result));
    }

    public Mono<PauseView> renew(UUID pauseId, String idempotencyKey) {
        UUID exactPauseId = Objects.requireNonNull(pauseId, "pauseId");
        return trustedActor().flatMap(actor -> databaseClient.sql("""
                        SELECT approval_id FROM renew_workspace_regression_ci_approval(
                            :pauseId, :requestedBy, :idempotencyKey
                        )
                        """)
                .bind("pauseId", exactPauseId)
                .bind("requestedBy", actor)
                .bind("idempotencyKey", token(idempotencyKey, "idempotencyKey", 160))
                .map((row, metadata) -> required(row, "approval_id", UUID.class))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J2_CI_APPROVAL_NOT_RENEWED"))))
                .then(find(exactPauseId))
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J2_CI_APPROVAL_PAUSE_NOT_FOUND_AFTER_RENEWAL")));
    }

    public Mono<PauseView> decide(DecisionCommand command) {
        DecisionCommand value = Objects.requireNonNull(command, "command");
        return find(value.pauseId())
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "J2_CI_APPROVAL_PAUSE_NOT_FOUND")))
                .flatMap(view -> {
                    if (!view.approvalId().equals(value.approvalId())) {
                        return Mono.error(new SecurityException(
                                "J2_CI_APPROVAL_IS_NOT_CURRENT"));
                    }
                    boolean exactDecisionReplay = view.approvalState()
                            == ApprovalState.valueOf(value.decision().name());
                    if (!"WAITING_APPROVAL".equals(view.taskStatus()) && !exactDecisionReplay) {
                        return Mono.error(new IllegalStateException(
                                "J2_CI_APPROVAL_TASK_NOT_WAITING"));
                    }
                    return trustedActor().flatMap(actor -> databaseClient.sql("""
                                    SELECT decision_id FROM decide_workspace_regression_ci_approval(
                                        :decisionId, :approvalId, :decision,
                                        :decidedBy, :reasonHash, :idempotencyKey
                                    )
                                    """)
                            .bind("decisionId", stableDecisionId(value))
                            .bind("approvalId", value.approvalId())
                            .bind("decision", value.decision().name())
                            .bind("decidedBy", actor)
                            .bind("reasonHash", sha256(value.reason()))
                            .bind("idempotencyKey", value.idempotencyKey())
                            .map((row, metadata) -> required(row, "decision_id", UUID.class))
                            .one()
                            .switchIfEmpty(Mono.error(new IllegalStateException(
                                    "J2_CI_APPROVAL_DECISION_NOT_STORED")))
                            .flatMap(ignored -> value.decision() == ApprovalDecision.APPROVED
                                    ? resume(value.pauseId(), value.approvalId())
                                    .flatMap(resume -> requireVerifiedResume(
                                            value.pauseId(), value.approvalId(),
                                            view.targetHash(), resume))
                                    .thenReturn(ignored)
                                    : Mono.just(ignored)));
                })
                .then(find(value.pauseId()))
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J2_CI_APPROVAL_PAUSE_NOT_FOUND_AFTER_DECISION")));
    }

    public Mono<ServerCiApprovalClaim> approvedClaim(UUID pauseId) {
        return claim(null, Objects.requireNonNull(pauseId, "pauseId"))
                .map(VerifiedCiApproval::claim);
    }

    @Override
    public Mono<VerifiedCiApproval> verify(ServerCiApprovalClaim claim) {
        ServerCiApprovalClaim supplied = Objects.requireNonNull(claim, "claim");
        return claim(supplied.approvalId(), null)
                .switchIfEmpty(Mono.error(new SecurityException(
                        "J2_CI_APPROVAL_NOT_CURRENT_OR_EXPIRED")))
                .map(stored -> {
                    if (!stored.claim().equals(supplied)) {
                        throw new SecurityException("J2_CI_APPROVAL_CLAIM_MISMATCH");
                    }
                    if (!RegressionHashing.ciApprovalTargetHash(supplied.target())
                            .equals(supplied.target().targetHash())
                            || !RegressionHashing.ciApprovalHash(supplied)
                            .equals(stored.approvalHash())) {
                        throw new SecurityException("J2_CI_APPROVAL_CLAIM_HASH_INVALID");
                    }
                    return stored;
                });
    }

    private Mono<VerifiedCiApproval> claim(UUID approvalId, UUID pauseId) {
        DatabaseClient.GenericExecuteSpec query = databaseClient.sql("""
                        SELECT request.*, decision.*
                        FROM agent_workspace_regression_ci_approval_requests request
                        JOIN agent_workspace_regression_ci_approval_decisions decision
                          ON decision.approval_id = request.approval_id
                        JOIN agent_workspace_regression_ci_pause_approval_links link
                          ON link.pause_id = request.pause_id AND link.approval_id = request.approval_id
                        JOIN agent_workspace_regression_ci_resume_events resume
                          ON resume.pause_id = request.pause_id
                         AND resume.approval_id = request.approval_id
                        WHERE (CAST(:approvalId AS UUID) IS NULL OR request.approval_id = :approvalId)
                          AND (CAST(:pauseId AS UUID) IS NULL OR request.pause_id = :pauseId)
                          AND decision.decision = 'APPROVED'
                          AND request.expires_at > clock_timestamp()
                          AND link.sequence_no = (SELECT max(latest.sequence_no)
                              FROM agent_workspace_regression_ci_pause_approval_links latest
                              WHERE latest.pause_id = request.pause_id)
                          AND request.request_hash = workspace_regression_ci_approval_request_hash(
                              request.approval_id, request.pause_id, request.target_hash,
                              request.requested_by, request.idempotency_key,
                              request.requested_at, request.expires_at)
                          AND link.link_hash = workspace_regression_ci_pause_link_hash(
                              link.pause_id, link.sequence_no, link.approval_id, link.linked_at)
                          AND request.target_hash = workspace_regression_ci_approval_target_hash(
                              request.scope_hash, request.workspace_id, request.journey_id,
                              request.ci_step_id, request.ci_request_id,
                              request.ci_idempotency_key, request.assessment_hash,
                              request.plan_hash, request.selected_test_set_hash,
                              request.ci_configuration_hash)
                          AND decision.target_hash = request.target_hash
                          AND decision.assessment_hash = request.assessment_hash
                          AND decision.evidence_content_hash = request.target_hash
                          AND decision.verified_at = decision.decided_at
                          AND decision.approval_hash = workspace_regression_ci_claim_approval_hash(
                              decision.approval_id, decision.target_hash,
                              decision.authority_id, decision.decided_by,
                              decision.approval_token_hash, decision.decided_at,
                              request.expires_at, decision.evidence_id,
                              decision.evidence_content_hash, decision.evidence_source)
                          AND resume.approval_hash = decision.approval_hash
                          AND resume.approval_target_hash = decision.target_hash
                        """);
        query = approvalId == null ? query.bindNull("approvalId", UUID.class)
                : query.bind("approvalId", approvalId);
        query = pauseId == null ? query.bindNull("pauseId", UUID.class)
                : query.bind("pauseId", pauseId);
        return query.map((row, metadata) -> verifiedApproval(row)).one();
    }

    private Mono<ResumeResult> resume(UUID pauseId, UUID approvalId) {
        return databaseClient.sql("""
                        SELECT * FROM resume_workspace_regression_ci_after_approval(
                            :pauseId, :approvalId
                        )
                        """)
                .bind("pauseId", pauseId)
                .bind("approvalId", approvalId)
                .map((row, metadata) -> new ResumeResult(
                        required(row, "task_status", String.class),
                        Boolean.TRUE.equals(row.get("resumed_new", Boolean.class)),
                        hash(required(row, "approval_hash", String.class), "approvalHash"),
                        hash(required(row, "approval_target_hash", String.class), "targetHash")))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J2_CI_APPROVAL_RESUME_TRANSITION_MISSING")));
    }

    private Mono<WaitResult> resumeApprovedWait(UUID pauseId, WaitResult result) {
        if (!ApprovalState.APPROVED.name().equals(result.approvalState())) {
            return Mono.just(result);
        }
        return resume(pauseId, result.approvalId())
                .flatMap(resume -> requireVerifiedResume(
                        pauseId, result.approvalId(), result.targetHash(), resume)
                        .thenReturn(new WaitResult(
                                resume.taskStatus(), result.approvalId(),
                                result.approvalState(), result.expiresAt(), result.targetHash())));
    }

    private Mono<Void> requireVerifiedResume(
            UUID pauseId,
            UUID approvalId,
            String expectedTargetHash,
            ResumeResult resume
    ) {
        if (!expectedTargetHash.equals(resume.targetHash())) {
            return Mono.error(new SecurityException(
                    "J2_CI_APPROVAL_RESUME_TARGET_MISMATCH"));
        }
        return approvedClaim(pauseId)
                .switchIfEmpty(Mono.error(new SecurityException(
                        "J2_CI_APPROVAL_RESUMED_CLAIM_MISSING")))
                .flatMap(claim -> {
                    if (!approvalId.equals(claim.approvalId())
                            || !expectedTargetHash.equals(claim.target().targetHash())) {
                        return Mono.error(new SecurityException(
                                "J2_CI_APPROVAL_RESUMED_CLAIM_MISMATCH"));
                    }
                    return verify(claim);
                })
                .flatMap(verified -> {
                    if (!resume.approvalHash().equals(verified.approvalHash())) {
                        return Mono.error(new SecurityException(
                                "J2_CI_APPROVAL_RESUME_HASH_MISMATCH"));
                    }
                    return find(pauseId);
                })
                .switchIfEmpty(Mono.error(new SecurityException(
                        "J2_CI_APPROVAL_RESUMED_PAUSE_UNVERIFIABLE")))
                .flatMap(view -> {
                    if (!approvalId.equals(view.approvalId())
                            || !expectedTargetHash.equals(view.targetHash())
                            || view.approvalState() != ApprovalState.APPROVED
                            || view.resumeId().isEmpty()) {
                        return Mono.error(new SecurityException(
                                "J2_CI_APPROVAL_RESUME_NOT_CONFIRMED"));
                    }
                    return Mono.<Void>empty();
                });
    }

    private VerifiedCiApproval verifiedApproval(Row row) {
        CiApprovalTarget unhashed = new CiApprovalTarget(
                hash(required(row, "scope_hash", String.class), "scopeHash"),
                required(row, "workspace_id", UUID.class),
                required(row, "journey_id", UUID.class),
                required(row, "ci_step_id", UUID.class),
                required(row, "ci_request_id", UUID.class),
                required(row, "ci_idempotency_key", String.class),
                hash(required(row, "assessment_hash", String.class), "assessmentHash"),
                hash(required(row, "plan_hash", String.class), "planHash"),
                hash(required(row, "selected_test_set_hash", String.class), "selectedTestSetHash"),
                hash(required(row, "ci_configuration_hash", String.class), "configurationHash"),
                hash(required(row, "target_hash", String.class), "targetHash"));
        EvidenceRef evidence = new EvidenceRef(
                required(row, "evidence_id", UUID.class), EvidenceKind.APPROVAL,
                hash(required(row, "evidence_content_hash", String.class), "evidenceContentHash"),
                EvidenceIntegrity.VERIFIED,
                required(row, "evidence_source", String.class),
                required(row, "approval_id", UUID.class).toString(),
                required(row, "decided_at", Instant.class));
        ServerCiApprovalClaim claim = new ServerCiApprovalClaim(
                required(row, "approval_id", UUID.class), unhashed,
                required(row, "authority_id", String.class),
                required(row, "decided_by", String.class),
                hash(required(row, "approval_token_hash", String.class), "approvalTokenHash"),
                evidence, required(row, "decided_at", Instant.class),
                required(row, "expires_at", Instant.class));
        return new VerifiedCiApproval(
                claim, required(row, "verifier_id", String.class),
                required(row, "verified_at", Instant.class),
                hash(required(row, "approval_hash", String.class), "approvalHash"));
    }

    private PauseView view(Row row) {
        return new PauseView(
                required(row, "pause_id", UUID.class),
                required(row, "workspace_id", UUID.class),
                required(row, "run_id", UUID.class),
                required(row, "plan_step_id", UUID.class),
                required(row, "plan_task_id", UUID.class),
                required(row, "ci_step_id", UUID.class),
                required(row, "ci_task_id", UUID.class),
                required(row, "ci_request_id", UUID.class),
                required(row, "ci_idempotency_key", String.class),
                required(row, "journey_id", UUID.class),
                hash(required(row, "scope_hash", String.class), "scopeHash"),
                hash(required(row, "assessment_hash", String.class), "assessmentHash"),
                hash(required(row, "plan_hash", String.class), "planHash"),
                hash(required(row, "selected_test_set_hash", String.class), "selectedTestSetHash"),
                hash(required(row, "ci_configuration_hash", String.class), "configurationHash"),
                hash(required(row, "target_hash", String.class), "targetHash"),
                selectedTests(required(row, "ordered_test_ids_json", String.class)),
                required(row, "requested_by", String.class),
                required(row, "approval_id", UUID.class),
                required(row, "requested_at", Instant.class),
                required(row, "expires_at", Instant.class),
                required(row, "task_status", String.class),
                ApprovalState.valueOf(required(row, "approval_state", String.class)),
                optional(row, "decided_by", String.class),
                optional(row, "decided_at", Instant.class),
                optional(row, "resume_id", UUID.class),
                required(row, "database_now", Instant.class));
    }

    private List<String> selectedTests(String json) {
        try {
            List<String> values = objectMapper.readValue(json, new TypeReference<>() { });
            if (values == null || values.isEmpty() || values.stream().anyMatch(item -> item == null || item.isBlank())) {
                throw new IllegalStateException("J2_CI_APPROVAL_SELECTED_TESTS_INVALID");
            }
            return List.copyOf(values);
        } catch (Exception error) {
            throw new IllegalStateException("J2_CI_APPROVAL_SELECTED_TESTS_INVALID", error);
        }
    }

    private Mono<String> trustedActor() {
        return Mono.defer(() -> securityContextAccessor.getCurrentTrustedIdentity()
                .map(this::actor)
                .filter(value -> !value.isBlank())
                .switchIfEmpty(Mono.error(new AccessDeniedException(
                        "J2_CI_APPROVAL_TRUSTED_ACTOR_REQUIRED"))));
    }

    private String actor(RequestIdentity identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) {
            return identity.userId().trim();
        }
        return identity.username() == null ? "" : identity.username().trim();
    }

    private UUID stableDecisionId(DecisionCommand command) {
        String canonical = "j2-ci-approval-decision-v1\n" + command.pauseId() + '\n'
                + command.approvalId() + '\n' + command.decision() + '\n'
                + command.idempotencyKey();
        return UUID.nameUUIDFromBytes(canonical.getBytes(StandardCharsets.UTF_8));
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        T value = row.get(column, type);
        if (value == null) {
            throw new IllegalStateException("J2_CI_APPROVAL_VALUE_MISSING:" + column);
        }
        return value;
    }

    private static <T> Optional<T> optional(Row row, String column, Class<T> type) {
        return Optional.ofNullable(row.get(column, type));
    }

    private static String hash(String value, String field) {
        String result = token(value, field, 64).toLowerCase(java.util.Locale.ROOT);
        if (!result.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " must be a SHA-256 hash");
        }
        return result;
    }

    private static String token(String value, String field, int maxLength) {
        String result = Objects.requireNonNull(value, field).trim();
        if (result.isEmpty() || result.length() > maxLength) {
            throw new IllegalArgumentException(field + " is empty or too long");
        }
        return result;
    }

    public enum ApprovalState { PENDING, APPROVED, REJECTED, EXPIRED }

    public enum ApprovalDecision { APPROVED, REJECTED }

    public record RegistrationCommand(UUID workspaceId, UUID runId, CiApprovalTarget target) {
        public RegistrationCommand {
            Objects.requireNonNull(workspaceId, "workspaceId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(target, "target");
            if (!workspaceId.equals(target.workspaceId())) {
                throw new IllegalArgumentException("J2_CI_APPROVAL_WORKSPACE_MISMATCH");
            }
            if (!RegressionHashing.ciApprovalTargetHash(target).equals(target.targetHash())) {
                throw new IllegalArgumentException("J2_CI_APPROVAL_TARGET_HASH_INVALID");
            }
        }
    }

    public record Registration(
            UUID pauseId, UUID approvalId, UUID planStepId, UUID planTaskId,
            UUID ciStepId, UUID ciTaskId, String targetHash,
            Instant expiresAt, boolean createdNew
    ) { }

    public record WaitCommand(UUID pauseId, UUID ciTaskId, String workerId, long fencingToken) {
        public WaitCommand {
            Objects.requireNonNull(pauseId, "pauseId");
            Objects.requireNonNull(ciTaskId, "ciTaskId");
            workerId = token(workerId, "workerId", 160);
            if (fencingToken < 1) throw new IllegalArgumentException("fencingToken must be positive");
        }
    }

    public record WaitResult(
            String taskStatus, UUID approvalId, String approvalState,
            Instant expiresAt, String targetHash
    ) { }

    public record DecisionCommand(
            UUID pauseId, UUID approvalId, ApprovalDecision decision,
            String reason, String idempotencyKey
    ) {
        public DecisionCommand {
            Objects.requireNonNull(pauseId, "pauseId");
            Objects.requireNonNull(approvalId, "approvalId");
            Objects.requireNonNull(decision, "decision");
            reason = token(reason, "reason", 4_000);
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record PauseView(
            UUID pauseId, UUID workspaceId, UUID runId,
            UUID planStepId, UUID planTaskId, UUID ciStepId, UUID ciTaskId,
            UUID ciRequestId, String ciIdempotencyKey, UUID journeyId,
            String scopeHash, String assessmentHash, String planHash,
            String selectedTestSetHash, String ciConfigurationHash, String targetHash,
            List<String> selectedTestIds, String requestedBy, UUID approvalId,
            Instant requestedAt, Instant expiresAt, String taskStatus, ApprovalState approvalState,
            Optional<String> decidedBy, Optional<Instant> decidedAt,
            Optional<UUID> resumeId, Instant databaseNow
    ) { }

    private record ResumeResult(
            String taskStatus, boolean resumedNew, String approvalHash, String targetHash
    ) { }
}
