package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserArtifactClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ExplorationRun;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.Finding;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.FindingPackage;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.FindingReviewItem;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.HumanReviewClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.HumanVerdict;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.SanitizationStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.SanitizedText;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Durable source of exact, authenticated decisions for the final J4 step. */
@Component
public final class J4FindingReviewCoordinator {

    public static final String FLOW_ID = "j4.finding-review";
    public static final String SOURCE_ID = "postgres-j4-finding-review-v1";

    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final SecurityContextAccessor securityContext;
    private final ExploratoryIntegrity integrity;

    public J4FindingReviewCoordinator(
            DatabaseClient database,
            ObjectMapper mapper,
            SecurityContextAccessor securityContext
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.securityContext = Objects.requireNonNull(securityContext, "securityContext");
        this.integrity = new ExploratoryIntegrity(new ExploratoryHashing(mapper));
    }

    public Mono<Registration> register(RegisterCommand command) {
        RegisterCommand value = Objects.requireNonNull(command, "command");
        return database.sql("""
                        SELECT * FROM register_agent_exploratory_review_pause(
                            :pauseId, :reviewId, :packageId, :workspaceRunId,
                            :reviewStepId, :idempotencyKey
                        )
                        """)
                .bind("pauseId", value.pauseId())
                .bind("reviewId", value.reviewId())
                .bind("packageId", value.packageId())
                .bind("workspaceRunId", value.workspaceRunId())
                .bind("reviewStepId", value.reviewStepId())
                .bind("idempotencyKey", value.idempotencyKey())
                .map((row, metadata) -> new Registration(
                        required(row, "pause_id", UUID.class),
                        required(row, "review_id", UUID.class),
                        required(row, "assistant_run_id", UUID.class),
                        required(row, "review_task_id", UUID.class),
                        hash(required(row, "package_hash", String.class), "packageHash"),
                        hash(required(row, "run_hash", String.class), "runHash"),
                        token(required(row, "requested_by", String.class), "requestedBy", 160),
                        required(row, "requested_at", Instant.class),
                        hash(required(row, "pause_hash", String.class), "pauseHash"),
                        Boolean.TRUE.equals(row.get("created_new", Boolean.class))))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J4_FINDING_REVIEW_PAUSE_NOT_REGISTERED")));
    }

    public Mono<WaitResult> waitForReview(WaitCommand command) {
        WaitCommand value = Objects.requireNonNull(command, "command");
        return database.sql("""
                        SELECT * FROM wait_agent_exploratory_finding_review(
                            :pauseId, :reviewTaskId, :workerId, :fencingToken
                        )
                        """)
                .bind("pauseId", value.pauseId())
                .bind("reviewTaskId", value.reviewTaskId())
                .bind("workerId", value.workerId())
                .bind("fencingToken", value.fencingToken())
                .map((row, metadata) -> new WaitResult(
                        required(row, "task_status", String.class),
                        Boolean.TRUE.equals(row.get("review_complete", Boolean.class)),
                        hash(required(row, "receipt_hash", String.class), "receiptHash")))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J4_FINDING_REVIEW_WAIT_TRANSITION_MISSING")));
    }

    public Mono<PauseView> findByAssistantRun(
            UUID assistantRunId,
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId
    ) {
        return pauseRecord("""
                WHERE pause.assistant_run_id = :assistantRunId
                  AND pause.workspace_id = :workspaceId
                  AND binding.tenant_id = :tenantId
                  AND binding.project_id = :projectId
                  AND binding.session_id = :sessionId
                """, spec -> spec
                .bind("assistantRunId", Objects.requireNonNull(assistantRunId, "assistantRunId"))
                .bind("workspaceId", Objects.requireNonNull(workspaceId, "workspaceId"))
                .bind("tenantId", token(tenantId, "tenantId", 120))
                .bind("projectId", Objects.requireNonNull(projectId, "projectId"))
                .bind("sessionId", Objects.requireNonNull(sessionId, "sessionId")))
                .flatMap(this::view);
    }

    public Mono<PauseView> find(UUID pauseId) {
        return pauseRecord("WHERE pause.pause_id = :pauseId",
                spec -> spec.bind("pauseId", Objects.requireNonNull(pauseId, "pauseId")))
                .flatMap(this::view);
    }

    public Mono<Boolean> belongsToScope(
            UUID pauseId,
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId
    ) {
        return database.sql("""
                        SELECT EXISTS(
                            SELECT 1 FROM agent_exploratory_review_pauses pause
                            JOIN agent_qa_assistant_run_bindings binding
                              ON binding.assistant_run_id = pause.assistant_run_id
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

    public Mono<PauseView> decide(DecisionCommand command) {
        DecisionCommand value = Objects.requireNonNull(command, "command");
        return trustedActor().flatMap(actor -> database.sql("""
                        SELECT * FROM decide_agent_exploratory_finding_review(
                            :decisionId, :pauseId, :findingId, :verdict,
                            :reproducedByHuman, :reviewerSubject, :noteHash,
                            :idempotencyKey
                        )
                        """)
                .bind("decisionId", value.decisionId())
                .bind("pauseId", value.pauseId())
                .bind("findingId", value.findingId())
                .bind("verdict", value.verdict().name())
                .bind("reproducedByHuman", value.reproducedByHuman())
                .bind("reviewerSubject", actor)
                .bind("noteHash", sha256(value.note()))
                .bind("idempotencyKey", value.idempotencyKey())
                .map((row, metadata) -> required(row, "decision_id", UUID.class))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J4_FINDING_REVIEW_DECISION_NOT_RECORDED"))))
                .then(find(value.pauseId()))
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J4_FINDING_REVIEW_PAUSE_NOT_FOUND_AFTER_DECISION")));
    }

    /** Rereads all immutable rows and only then constructs the claim used by J4. */
    public Mono<HumanReviewClaim> authoritativeClaim(FindingPackage expected) {
        FindingPackage findings = Objects.requireNonNull(expected, "findings");
        return pauseRecord("WHERE pause.package_id = :packageId",
                spec -> spec.bind("packageId", findings.packageId()))
                .flatMap(record -> decisions(record.pauseId())
                        .flatMap(values -> Mono.justOrEmpty(claim(record, values, findings))));
    }

    public Mono<BrowserArtifactClaim> materialClaim(UUID pauseId, UUID artifactId) {
        return pauseRecord("WHERE pause.pause_id = :pauseId",
                spec -> spec.bind("pauseId", Objects.requireNonNull(pauseId, "pauseId")))
                .map(record -> {
                    UUID exactArtifactId = Objects.requireNonNull(artifactId, "artifactId");
                    Set<UUID> referenced = record.findings().findings().stream()
                            .flatMap(finding -> finding.evidenceArtifactIds().stream())
                            .collect(java.util.stream.Collectors.toUnmodifiableSet());
                    if (!referenced.contains(exactArtifactId)) {
                        throw new AccessDeniedException("J4_FINDING_MATERIAL_NOT_REFERENCED");
                    }
                    List<BrowserArtifactClaim> matching = artifacts(record.browserRun()).stream()
                            .filter(claim -> claim.artifactId().equals(exactArtifactId)).toList();
                    if (matching.size() != 1) {
                        throw new SecurityException("J4_FINDING_MATERIAL_NOT_EXACT");
                    }
                    return matching.getFirst();
                });
    }

    private Mono<PauseView> view(PauseRecord record) {
        return decisions(record.pauseId()).map(values -> {
            Map<UUID, DecisionRecord> byFinding = new HashMap<>();
            values.forEach(value -> byFinding.put(value.findingId(), value));
            Map<UUID, BrowserArtifactClaim> claims = new HashMap<>();
            artifacts(record.browserRun()).forEach(claim -> claims.put(claim.artifactId(), claim));
            List<FindingView> findings = record.findings().findings().stream().map(finding -> {
                List<MaterialView> materials = finding.evidenceArtifactIds().stream().map(id -> {
                    BrowserArtifactClaim claim = claims.get(id);
                    if (claim == null) throw new SecurityException("J4_FINDING_MATERIAL_CLAIM_MISSING");
                    return new MaterialView(claim.artifactId(), claim.kind().name(),
                            claim.safeStorageRef(), claim.safeContentHash(), claim.byteSize());
                }).toList();
                DecisionRecord decision = byFinding.get(finding.findingId());
                return new FindingView(finding.findingId(), finding.severity().name(),
                        finding.title().value(), finding.observed().value(), finding.expected().value(),
                        finding.reproductionActionIds(), materials,
                        decision == null ? Optional.empty() : Optional.of(decision.view()));
            }).toList();
            boolean complete = findings.stream().allMatch(item -> item.decision().isPresent());
            return new PauseView(record.pauseId(), record.reviewId(), record.packageId(),
                    record.workspaceId(), record.workspaceRunId(), record.assistantRunId(),
                    record.reviewStepId(), record.reviewTaskId(), record.packageHash(),
                    record.runHash(), record.requestedBy(), record.requestedAt(),
                    record.pauseHash(), record.taskStatus(), complete ? ReviewState.COMPLETED : ReviewState.PENDING,
                    findings, record.databaseNow());
        });
    }

    private HumanReviewClaim claim(
            PauseRecord record,
            List<DecisionRecord> decisions,
            FindingPackage expected
    ) {
        requireExactPackage(record, expected);
        Map<UUID, DecisionRecord> byFinding = new HashMap<>();
        decisions.forEach(value -> {
            if (byFinding.put(value.findingId(), value) != null) {
                throw new SecurityException("J4_FINDING_REVIEW_DECISION_DUPLICATED");
            }
        });
        if (byFinding.size() != expected.findings().size()) return null;
        List<FindingReviewItem> items = new ArrayList<>();
        String reviewer = null;
        Instant reviewedAt = null;
        for (Finding finding : expected.findings()) {
            DecisionRecord decision = byFinding.get(finding.findingId());
            if (decision == null) return null;
            if (reviewer != null && !reviewer.equals(decision.reviewerSubject())) {
                throw new SecurityException("J4_FINDING_REVIEW_REVIEWER_SUBSTITUTION");
            }
            reviewer = decision.reviewerSubject();
            reviewedAt = reviewedAt == null || decision.decidedAt().isAfter(reviewedAt)
                    ? decision.decidedAt() : reviewedAt;
            String note = "Independent decision: " + decision.verdict()
                    + "; note hash " + decision.noteHash().substring(0, 16);
            items.add(new FindingReviewItem(finding.findingId(),
                    HumanVerdict.valueOf(decision.verdict()), decision.reproducedByHuman(),
                    new SanitizedText(note, SanitizationStatus.CLEAN,
                            sha256("j4-human-review-note-v1\n" + decision.decisionHash()))));
        }
        if (reviewer == null || reviewedAt == null) return null;
        return new HumanReviewClaim(record.reviewId(), expected.packageId(), expected.journeyId(),
                expected.runId(), expected.scope(), expected.packageHash(), expected.runHash(),
                reviewer, items, reviewedAt, "j4-finding-review:" + record.pauseId(),
                record.receiptHash());
    }

    private void requireExactPackage(PauseRecord record, FindingPackage expected) {
        integrity.requireFindings(record.findings(), record.browserRun());
        if (!record.findings().equals(expected)
                || !record.packageId().equals(expected.packageId())
                || !record.packageHash().equals(expected.packageHash())
                || !record.runHash().equals(expected.runHash())) {
            throw new SecurityException("J4_FINDING_REVIEW_PACKAGE_SUBSTITUTION");
        }
    }

    private List<BrowserArtifactClaim> artifacts(ExplorationRun run) {
        return run.trace().stream()
                .flatMap(entry -> entry.receipt().claim().artifacts().stream())
                .sorted(Comparator.comparing(value -> value.artifactId().toString()))
                .toList();
    }

    private Mono<PauseRecord> pauseRecord(
            String where,
            java.util.function.UnaryOperator<DatabaseClient.GenericExecuteSpec> binder
    ) {
        String sql = """
                SELECT pause.pause_id, pause.review_id, pause.package_id,
                       pause.workspace_id, pause.workspace_run_id, pause.assistant_run_id,
                       pause.review_step_id, pause.review_task_id, pause.package_hash,
                       pause.run_hash, pause.requested_by, pause.requested_at,
                       pause.pause_hash, finding.findings_json, run.run_json,
                       task.status AS task_status, clock_timestamp() AS database_now,
                       agent_exploratory_finding_review_receipt_hash(pause.pause_id) AS receipt_hash
                FROM agent_exploratory_review_pauses pause
                JOIN agent_exploratory_findings finding ON finding.package_id = pause.package_id
                JOIN agent_exploratory_runs run ON run.run_id = pause.browser_run_id
                JOIN agent_runtime_tasks task ON task.id = pause.review_task_id
                JOIN agent_qa_assistant_run_bindings binding
                  ON binding.assistant_run_id = pause.assistant_run_id
                """ + where;
        return binder.apply(database.sql(sql))
                .map((row, metadata) -> pauseRecord(row))
                .one();
    }

    private PauseRecord pauseRecord(Row row) {
        FindingPackage findings = decode(required(row, "findings_json", String.class), FindingPackage.class,
                "J4_FINDING_REVIEW_PACKAGE_JSON_INVALID");
        ExplorationRun run = decode(required(row, "run_json", String.class), ExplorationRun.class,
                "J4_FINDING_REVIEW_RUN_JSON_INVALID");
        return new PauseRecord(required(row, "pause_id", UUID.class),
                required(row, "review_id", UUID.class), required(row, "package_id", UUID.class),
                required(row, "workspace_id", UUID.class), required(row, "workspace_run_id", UUID.class),
                required(row, "assistant_run_id", UUID.class), required(row, "review_step_id", UUID.class),
                required(row, "review_task_id", UUID.class),
                hash(required(row, "package_hash", String.class), "packageHash"),
                hash(required(row, "run_hash", String.class), "runHash"),
                token(required(row, "requested_by", String.class), "requestedBy", 160),
                required(row, "requested_at", Instant.class),
                hash(required(row, "pause_hash", String.class), "pauseHash"),
                token(required(row, "task_status", String.class), "taskStatus", 40),
                required(row, "database_now", Instant.class),
                hash(required(row, "receipt_hash", String.class), "receiptHash"), findings, run);
    }

    private Mono<List<DecisionRecord>> decisions(UUID pauseId) {
        return database.sql("""
                        SELECT decision_id, finding_id, verdict, reproduced_by_human,
                               reviewer_subject, note_hash, idempotency_key,
                               decided_at, decision_hash
                        FROM agent_exploratory_finding_review_decisions
                        WHERE pause_id = :pauseId
                        ORDER BY finding_id
                        """)
                .bind("pauseId", pauseId)
                .map((row, metadata) -> new DecisionRecord(
                        required(row, "decision_id", UUID.class),
                        required(row, "finding_id", UUID.class),
                        token(required(row, "verdict", String.class), "verdict", 32),
                        Boolean.TRUE.equals(row.get("reproduced_by_human", Boolean.class)),
                        token(required(row, "reviewer_subject", String.class), "reviewerSubject", 160),
                        hash(required(row, "note_hash", String.class), "noteHash"),
                        token(required(row, "idempotency_key", String.class), "idempotencyKey", 200),
                        required(row, "decided_at", Instant.class),
                        hash(required(row, "decision_hash", String.class), "decisionHash")))
                .all().collectList().map(List::copyOf);
    }

    private Mono<String> trustedActor() {
        return Mono.defer(() -> securityContext.getCurrentTrustedIdentity()
                .map(this::actor)
                .filter(value -> !value.isBlank())
                .switchIfEmpty(Mono.error(new AccessDeniedException(
                        "J4_FINDING_REVIEW_TRUSTED_ACTOR_REQUIRED"))));
    }

    private String actor(RequestIdentity identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) return identity.userId().trim();
        return identity.username() == null ? "" : identity.username().trim();
    }

    private <T> T decode(String json, Class<T> type, String failureCode) {
        try {
            return mapper.readValue(json, type);
        } catch (Exception error) {
            throw new IllegalStateException(failureCode, error);
        }
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        T value = row.get(column, type);
        if (value == null) throw new IllegalStateException("J4_FINDING_REVIEW_VALUE_MISSING:" + column);
        return value;
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(Objects.requireNonNull(value, "value").getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static String hash(String value, String field) {
        String result = token(value, field, 64).toLowerCase(java.util.Locale.ROOT);
        if (!result.matches("[0-9a-f]{64}")) throw new IllegalArgumentException(field + " must be SHA-256");
        return result;
    }

    private static String token(String value, String field, int maxLength) {
        String result = Objects.requireNonNull(value, field).trim();
        if (result.isEmpty() || result.length() > maxLength) {
            throw new IllegalArgumentException(field + " is empty or too long");
        }
        return result;
    }

    public record RegisterCommand(
            UUID pauseId, UUID reviewId, UUID packageId, UUID workspaceRunId,
            UUID reviewStepId, String idempotencyKey
    ) {
        public RegisterCommand {
            Objects.requireNonNull(pauseId, "pauseId");
            Objects.requireNonNull(reviewId, "reviewId");
            Objects.requireNonNull(packageId, "packageId");
            Objects.requireNonNull(workspaceRunId, "workspaceRunId");
            Objects.requireNonNull(reviewStepId, "reviewStepId");
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 200);
        }
    }

    public record Registration(
            UUID pauseId, UUID reviewId, UUID assistantRunId, UUID reviewTaskId,
            String packageHash, String runHash, String requestedBy,
            Instant requestedAt, String pauseHash, boolean createdNew
    ) { }

    public record WaitCommand(UUID pauseId, UUID reviewTaskId, String workerId, long fencingToken) {
        public WaitCommand {
            Objects.requireNonNull(pauseId, "pauseId");
            Objects.requireNonNull(reviewTaskId, "reviewTaskId");
            workerId = token(workerId, "workerId", 160);
            if (fencingToken < 1) throw new IllegalArgumentException("fencingToken must be positive");
        }
    }

    public record WaitResult(String taskStatus, boolean reviewComplete, String receiptHash) { }

    public record DecisionCommand(
            UUID decisionId, UUID pauseId, UUID findingId, HumanVerdict verdict,
            boolean reproducedByHuman, String note, String idempotencyKey
    ) {
        public DecisionCommand {
            Objects.requireNonNull(decisionId, "decisionId");
            Objects.requireNonNull(pauseId, "pauseId");
            Objects.requireNonNull(findingId, "findingId");
            Objects.requireNonNull(verdict, "verdict");
            if (verdict == HumanVerdict.CONFIRMED && !reproducedByHuman) {
                throw new IllegalArgumentException("J4_CONFIRMED_FINDING_MUST_BE_REPRODUCED");
            }
            note = token(note, "note", 4_000);
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 200);
        }
    }

    public enum ReviewState { PENDING, COMPLETED }

    public record MaterialView(
            UUID artifactId, String kind, String safeStorageRef,
            String contentHash, long byteSize
    ) { }

    public record DecisionView(
            UUID decisionId, String verdict, boolean reproducedByHuman,
            String reviewerSubject, String noteHash, Instant decidedAt, String decisionHash
    ) { }

    public record FindingView(
            UUID findingId, String severity, String title, String observed, String expected,
            List<UUID> reproductionActionIds, List<MaterialView> materials,
            Optional<DecisionView> decision
    ) {
        public FindingView {
            reproductionActionIds = List.copyOf(reproductionActionIds);
            materials = List.copyOf(materials);
            decision = decision == null ? Optional.empty() : decision;
        }
    }

    public record PauseView(
            UUID pauseId, UUID reviewId, UUID packageId, UUID workspaceId,
            UUID workspaceRunId, UUID assistantRunId, UUID reviewStepId, UUID reviewTaskId,
            String packageHash, String runHash, String requestedBy, Instant requestedAt,
            String pauseHash, String taskStatus, ReviewState reviewState,
            List<FindingView> findings, Instant databaseNow
    ) {
        public PauseView { findings = List.copyOf(findings); }
    }

    private record PauseRecord(
            UUID pauseId, UUID reviewId, UUID packageId, UUID workspaceId,
            UUID workspaceRunId, UUID assistantRunId, UUID reviewStepId, UUID reviewTaskId,
            String packageHash, String runHash, String requestedBy, Instant requestedAt,
            String pauseHash, String taskStatus, Instant databaseNow, String receiptHash,
            FindingPackage findings, ExplorationRun browserRun
    ) { }

    private record DecisionRecord(
            UUID decisionId, UUID findingId, String verdict, boolean reproducedByHuman,
            String reviewerSubject, String noteHash, String idempotencyKey,
            Instant decidedAt, String decisionHash
    ) {
        DecisionView view() {
            return new DecisionView(decisionId, verdict, reproducedByHuman,
                    reviewerSubject, noteHash, decidedAt, decisionHash);
        }
    }
}
