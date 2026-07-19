package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities;
import io.r2dbc.postgresql.codec.Json;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;

/**
 * Registers an exact, immutable set of successful J1-J6 workspace runs and exposes
 * six neutral J7 evidence reads. It deliberately does not depend on any J1-J6 class.
 */
@Component
public final class ReleaseEvidenceSelectionRegistry {

    private static final Logger LOGGER =
        LoggerFactory.getLogger(ReleaseEvidenceSelectionRegistry.class);

    private static final String WRAPPER_SCHEMA = "workspace-step-artifact-v1";
    private static final Set<String> WRAPPER_FIELDS = Set.of(
        "schemaVersion", "artifactType", "summary", "value");
    private static final Set<String> RECEIPT_CLAIM_FIELDS = Set.of(
        "artifactId", "artifactType", "contentHash", "size", "verificationId");
    private static final Set<String> RECEIPT_FIELDS = Set.of(
        "schemaVersion", "receiptId", "workspaceId", "boardId", "runId",
        "stepId", "taskId", "tenantId", "projectId", "sessionId", "workerId",
        "fencingToken", "capabilityId", "capabilityVersion", "inputHash",
        "outputHash", "outcome", "exitCode", "artifacts", "verifierId",
        "verificationEvidenceHash", "verifiedAt");
    private static final String TRUSTED_RECEIPT_VERIFIER =
        "workspace-execution-artifact-store-v1";
    private static final String LEDGER_READ_FAILURE_CODE =
        "J7_RELEASE_EVIDENCE_LEDGER_READ_FAILED";
    private static final Duration EVIDENCE_LIFETIME = Duration.ofDays(7);
    private static final Map<JourneySource, SourceContract> SOURCE_CONTRACTS = sourceContracts();

    private final DatabaseClient databaseClient;
    private final ObjectMapper mapper;
    private final ReleaseHashing hashing;

    public ReleaseEvidenceSelectionRegistry(
        DatabaseClient databaseClient,
        ObjectMapper objectMapper
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.mapper = Objects.requireNonNull(objectMapper, "objectMapper")
            .copy().findAndRegisterModules()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        this.hashing = new ReleaseHashing(objectMapper);
    }

    public Mono<RegisteredSelection> register(RegistrationCommand command) {
        RegistrationCommand value = Objects.requireNonNull(command, "command");
        String runsJson;
        try {
            Map<String, String> runs = new LinkedHashMap<>();
            for (JourneySource source : JourneySource.values()) {
                runs.put(source.name(), value.sourceRunIds().get(source).toString());
            }
            runsJson = mapper.writeValueAsString(runs);
        } catch (Exception error) {
            return Mono.error(new ReleaseGateException(
                ReleaseFailureCode.SNAPSHOT_INTEGRITY_MISMATCH,
                "J7_RELEASE_SELECTION_ENCODING_FAILED", error));
        }
        return databaseClient.sql("""
                SELECT stored_selection_id, stored_task_board_id, stored_task_id,
                       stored_selection_hash, created_new
                FROM register_agent_release_evidence_selection(
                    :selectionId, :workspaceId, :releaseRunId, :releaseStepId,
                    :tenantId, :projectId, :sessionId, :releaseId, :releaseVersion,
                    :candidateId, :environment, :sourceRevision, :asOf,
                    :candidateArtifactId, :candidateArtifactHash,
                    :evidenceArtifactId, :evidenceArtifactHash, CAST(:runs AS JSONB)
                )
                """)
            .bind("selectionId", value.selectionId())
            .bind("workspaceId", value.workspaceId())
            .bind("releaseRunId", value.releaseRunId())
            .bind("releaseStepId", value.releaseStepId())
            .bind("tenantId", value.tenantId())
            .bind("projectId", value.projectId())
            .bind("sessionId", value.sessionId())
            .bind("releaseId", value.releaseId())
            .bind("releaseVersion", value.releaseVersion())
            .bind("candidateId", value.candidateId())
            .bind("environment", value.environment())
            .bind("sourceRevision", value.sourceRevision())
            .bind("asOf", value.asOf())
            .bind("candidateArtifactId", value.candidateArtifactId())
            .bind("candidateArtifactHash", value.candidateArtifactHash())
            .bind("evidenceArtifactId", value.evidenceArtifactId())
            .bind("evidenceArtifactHash", value.evidenceArtifactHash())
            .bind("runs", Json.of(runsJson))
            .map((row, metadata) -> {
                UUID selectionId = required(row.get("stored_selection_id", UUID.class), "selectionId");
                UUID taskBoardId = required(row.get("stored_task_board_id", UUID.class), "taskBoardId");
                UUID taskId = required(row.get("stored_task_id", UUID.class), "taskId");
                String selectionHash = hash(row.get("stored_selection_hash", String.class), "selectionHash");
                ReleaseScope scope = new ReleaseScope(
                    value.tenantId(), value.projectId(), value.workspaceId(), taskBoardId, taskId,
                    value.releaseId(), value.releaseVersion(), value.candidateId(),
                    value.environment(), value.sourceRevision());
                return new RegisteredSelection(
                    selectionId, scope, value.sessionId(), value.asOf(), selectionHash,
                    value.candidateArtifactId(), value.candidateArtifactHash(),
                    value.evidenceArtifactId(), value.evidenceArtifactHash(),
                    value.sourceRunIds(), Boolean.TRUE.equals(row.get("created_new", Boolean.class)));
            })
            .one()
            .switchIfEmpty(Mono.error(new ReleaseGateException(
                ReleaseFailureCode.STORAGE_REJECTED,
                "J7_RELEASE_SELECTION_NOT_STORED")))
            .onErrorMap(error -> error instanceof ReleaseGateException
                ? error : new ReleaseGateException(
                ReleaseFailureCode.STORAGE_REJECTED,
                "J7_RELEASE_SELECTION_REJECTED", error));
    }

    public Mono<EvidenceReadResult> read(JourneySource source, EvidenceQuery query) {
        JourneySource exactSource = Objects.requireNonNull(source, "source");
        EvidenceQuery exactQuery = Objects.requireNonNull(query, "query");
        SourceContract contract = SOURCE_CONTRACTS.get(exactSource);
        return ledgerArtifacts(exactSource, exactQuery, contract)
            .collectList()
            .map(rows -> toReadResult(exactSource, exactQuery, contract, rows))
            .doOnError(error -> LOGGER.warn(
                "{} for source {}", LEDGER_READ_FAILURE_CODE, exactSource))
            .onErrorReturn(new EvidenceReadResult(
                exactSource, ReadStatus.UNAVAILABLE, null, exactQuery.asOf(),
                "J7_" + exactSource.name() + "_LEDGER_READ_FAILED"));
    }

    private Flux<LedgerArtifact> ledgerArtifacts(
        JourneySource source,
        EvidenceQuery query,
        SourceContract contract
    ) {
        return databaseClient.sql("""
                SELECT selection.selection_id, selection.selection_hash,
                       selection.workspace_id AS selection_workspace_id,
                       selection.task_board_id AS selection_board_id,
                       selection.task_id AS selection_task_id,
                       selection.tenant_id AS selection_tenant_id,
                       selection.project_id AS selection_project_id,
                       selection.session_id AS selection_session_id,
                       capture_binding.capture_id,
                       capture_binding.selection_hash AS bound_selection_hash,
                       binding.source_run_id, binding.route_journey AS bound_route_journey,
                       binding.source_revision AS bound_source_revision,
                       capture_run.run_receipt_set_hash,
                       agent_j7_source_run_receipt_set_hash(binding.source_run_id)
                           AS current_run_receipt_set_hash,
                       source_run.board_id AS source_run_board_id,
                       source_run.route_journey AS source_run_route_journey,
                       source_run.execution_kind AS source_run_execution_kind,
                       source_run.tenant_id AS source_run_tenant_id,
                       source_run.project_id AS source_run_project_id,
                       source_run.session_id AS source_run_session_id,
                       source_run.started_at AS source_run_started_at,
                       artifact.artifact_id, artifact.artifact_type,
                       artifact.content_hash, artifact.content_size,
                       artifact.payload_json, artifact.created_at,
                       artifact.workspace_id AS artifact_workspace_id,
                       artifact.board_id AS artifact_board_id,
                       artifact.run_id AS artifact_run_id,
                       artifact.step_id AS artifact_step_id,
                       artifact.task_id AS artifact_task_id,
                       artifact.tenant_id AS artifact_tenant_id,
                       artifact.project_id AS artifact_project_id,
                       artifact.session_id AS artifact_session_id,
                       step.id AS source_step_id, step.step_key,
                       step.queue_task_id AS source_task_id,
                       step.capability_id AS step_capability_id,
                       step.capability_version AS step_capability_version,
                       step.input_payload_json AS step_input_payload_json,
                       step.input_hash AS step_input_hash,
                       task.board_id AS source_task_board_id,
                       task.status AS source_task_status,
                       task.claim_version AS source_task_claim_version,
                       receipt.receipt_id, receipt.receipt_digest,
                       receipt.receipt_json, receipt.artifacts_json,
                       receipt.run_id AS receipt_run_id,
                       receipt.step_id AS receipt_step_id,
                       receipt.task_id AS receipt_task_id,
                       receipt.board_id AS receipt_board_id,
                       receipt.worker_id AS receipt_worker_id,
                       receipt.fencing_token AS receipt_fencing_token,
                       receipt.capability_id AS receipt_capability_id,
                       receipt.capability_version AS receipt_capability_version,
                       receipt.input_hash AS receipt_input_hash,
                       receipt.output_hash AS receipt_output_hash,
                       receipt.outcome AS receipt_outcome,
                       receipt.exit_code AS receipt_exit_code,
                       receipt.verifier_id, receipt.verification_evidence_hash,
                       receipt.verified_at
                FROM agent_release_evidence_selections selection
                JOIN agent_release_evidence_selection_runs binding
                  ON binding.selection_id = selection.selection_id
                 AND binding.journey_source = :source
                JOIN agent_release_evidence_selection_capture_bindings capture_binding
                  ON capture_binding.selection_id = selection.selection_id
                 AND capture_binding.workspace_id = selection.workspace_id
                 AND capture_binding.source_revision = selection.source_revision
                 AND capture_binding.as_of = selection.as_of
                 AND capture_binding.selection_hash = selection.selection_hash
                JOIN agent_release_evidence_selection_capture_runs capture_run
                  ON capture_run.selection_id = selection.selection_id
                 AND capture_run.capture_id = capture_binding.capture_id
                 AND capture_run.journey_source = binding.journey_source
                 AND capture_run.source_run_id = binding.source_run_id
                JOIN agent_task_workspace_runs source_run
                  ON source_run.id = binding.source_run_id
                JOIN agent_task_workspace_execution_artifacts artifact
                  ON artifact.run_id = binding.source_run_id
                 AND artifact.workspace_id = selection.workspace_id
                JOIN agent_task_workspace_run_steps step
                  ON step.id = artifact.step_id AND step.run_id = binding.source_run_id
                JOIN agent_runtime_tasks task
                  ON task.id = step.queue_task_id
                JOIN agent_task_workspace_step_receipts receipt
                  ON receipt.step_id = step.id AND receipt.outcome = 'SUCCEEDED'
                 AND receipt.exit_code = 0
                WHERE selection.workspace_id = :workspaceId
                  AND selection.tenant_id = :tenantId
                  AND selection.project_id = :projectId
                  AND selection.release_id = :releaseId
                  AND selection.release_version = :releaseVersion
                  AND selection.candidate_id = :candidateId
                  AND selection.environment = :environment
                  AND selection.source_revision = :sourceRevision
                  AND selection.as_of = :asOf
                  AND selection.task_board_id = :taskBoardId
                  AND selection.task_id = :taskId
                  AND artifact.artifact_type IN (:firstArtifactType, :secondArtifactType)
                ORDER BY artifact.artifact_type, artifact.artifact_id
                """)
            .bind("source", source.name())
            .bind("workspaceId", query.scope().workspaceId())
            .bind("tenantId", query.scope().tenantId())
            .bind("projectId", query.scope().projectId())
            .bind("releaseId", query.scope().releaseId())
            .bind("releaseVersion", query.scope().releaseVersion())
            .bind("candidateId", query.scope().candidateId())
            .bind("environment", query.scope().environment())
            .bind("sourceRevision", query.scope().sourceRevision())
            .bind("asOf", query.asOf())
            .bind("taskBoardId", query.scope().taskBoardId())
            .bind("taskId", query.scope().taskId())
            .bind("firstArtifactType", contract.first().artifactType())
            .bind("secondArtifactType", contract.second().artifactType())
            .map((row, metadata) -> new LedgerArtifact(
                required(row.get("selection_id", UUID.class), "selectionId"),
                hash(row.get("selection_hash", String.class), "selectionHash"),
                required(row.get("selection_workspace_id", UUID.class), "selectionWorkspaceId"),
                required(row.get("selection_board_id", UUID.class), "selectionBoardId"),
                required(row.get("selection_task_id", UUID.class), "selectionTaskId"),
                text(row.get("selection_tenant_id", String.class), "selectionTenantId"),
                required(row.get("selection_project_id", UUID.class), "selectionProjectId"),
                required(row.get("selection_session_id", UUID.class), "selectionSessionId"),
                required(row.get("capture_id", UUID.class), "captureId"),
                hash(row.get("bound_selection_hash", String.class), "boundSelectionHash"),
                required(row.get("source_run_id", UUID.class), "sourceRunId"),
                text(row.get("bound_route_journey", String.class), "boundRouteJourney"),
                text(row.get("bound_source_revision", String.class), "boundSourceRevision"),
                hash(row.get("run_receipt_set_hash", String.class), "runReceiptSetHash"),
                hash(row.get("current_run_receipt_set_hash", String.class),
                    "currentRunReceiptSetHash"),
                required(row.get("source_run_board_id", UUID.class), "sourceRunBoardId"),
                text(row.get("source_run_route_journey", String.class), "sourceRunRouteJourney"),
                text(row.get("source_run_execution_kind", String.class), "sourceRunExecutionKind"),
                text(row.get("source_run_tenant_id", String.class), "sourceRunTenantId"),
                required(row.get("source_run_project_id", UUID.class), "sourceRunProjectId"),
                required(row.get("source_run_session_id", UUID.class), "sourceRunSessionId"),
                required(row.get("source_run_started_at", Instant.class), "sourceRunStartedAt"),
                required(row.get("artifact_id", UUID.class), "artifactId"),
                text(row.get("artifact_type", String.class), "artifactType"),
                hash(row.get("content_hash", String.class), "contentHash"),
                required(row.get("content_size", Long.class), "contentSize"),
                text(row.get("payload_json", String.class), "payloadJson"),
                required(row.get("created_at", Instant.class), "createdAt"),
                required(row.get("artifact_workspace_id", UUID.class), "artifactWorkspaceId"),
                required(row.get("artifact_board_id", UUID.class), "artifactBoardId"),
                required(row.get("artifact_run_id", UUID.class), "artifactRunId"),
                required(row.get("artifact_step_id", UUID.class), "artifactStepId"),
                required(row.get("artifact_task_id", UUID.class), "artifactTaskId"),
                text(row.get("artifact_tenant_id", String.class), "artifactTenantId"),
                required(row.get("artifact_project_id", UUID.class), "artifactProjectId"),
                required(row.get("artifact_session_id", UUID.class), "artifactSessionId"),
                required(row.get("source_step_id", UUID.class), "sourceStepId"),
                text(row.get("step_key", String.class), "stepKey"),
                required(row.get("source_task_id", UUID.class), "sourceTaskId"),
                text(row.get("step_capability_id", String.class), "stepCapabilityId"),
                text(row.get("step_capability_version", String.class), "stepCapabilityVersion"),
                text(row.get("step_input_payload_json", String.class), "stepInputPayloadJson"),
                hash(row.get("step_input_hash", String.class), "stepInputHash"),
                required(row.get("source_task_board_id", UUID.class), "sourceTaskBoardId"),
                text(row.get("source_task_status", String.class), "sourceTaskStatus"),
                required(row.get("source_task_claim_version", Long.class), "sourceTaskClaimVersion"),
                required(row.get("receipt_id", UUID.class), "receiptId"),
                hash(row.get("receipt_digest", String.class), "receiptDigest"),
                text(row.get("receipt_json", String.class), "receiptJson"),
                text(row.get("artifacts_json", String.class), "artifactsJson"),
                required(row.get("receipt_run_id", UUID.class), "receiptRunId"),
                required(row.get("receipt_step_id", UUID.class), "receiptStepId"),
                required(row.get("receipt_task_id", UUID.class), "receiptTaskId"),
                required(row.get("receipt_board_id", UUID.class), "receiptBoardId"),
                text(row.get("receipt_worker_id", String.class), "receiptWorkerId"),
                required(row.get("receipt_fencing_token", Long.class), "receiptFencingToken"),
                text(row.get("receipt_capability_id", String.class), "receiptCapabilityId"),
                text(row.get("receipt_capability_version", String.class),
                    "receiptCapabilityVersion"),
                hash(row.get("receipt_input_hash", String.class), "receiptInputHash"),
                hash(row.get("receipt_output_hash", String.class), "receiptOutputHash"),
                text(row.get("receipt_outcome", String.class), "receiptOutcome"),
                required(row.get("receipt_exit_code", Integer.class), "receiptExitCode"),
                text(row.get("verifier_id", String.class), "verifierId"),
                hash(row.get("verification_evidence_hash", String.class), "verificationEvidenceHash"),
                required(row.get("verified_at", Instant.class), "verifiedAt")))
            .all();
    }

    private EvidenceReadResult toReadResult(
        JourneySource source,
        EvidenceQuery query,
        SourceContract contract,
        List<LedgerArtifact> rows
    ) {
        if (rows.isEmpty()) {
            return new EvidenceReadResult(
                source, ReadStatus.MISSING, null, query.asOf(),
                "J7_" + source.name() + "_VERIFIED_ARTIFACTS_MISSING");
        }
        Set<String> types = new HashSet<>();
        Set<UUID> sourceRuns = new HashSet<>();
        Set<UUID> selections = new HashSet<>();
        Set<UUID> captures = new HashSet<>();
        Set<String> selectionHashes = new HashSet<>();
        Set<String> receiptSetHashes = new HashSet<>();
        Map<String, JsonNode> selectedValues = new LinkedHashMap<>();
        List<EvidenceArtifact> artifacts = new ArrayList<>();
        Instant capturedAt = Instant.EPOCH;
        for (LedgerArtifact row : rows) {
            types.add(row.artifactType());
            sourceRuns.add(row.sourceRunId());
            selections.add(row.selectionId());
            captures.add(row.captureId());
            selectionHashes.add(row.selectionHash());
            receiptSetHashes.add(row.runReceiptSetHash());
            validateLedgerArtifact(source, query, row);
            JsonNode value = parse(row.payloadJson()).path("value");
            if (selectedValues.put(row.artifactType(), value) != null) {
                throw new SecurityException("J7_RELEASE_ARTIFACT_TYPE_DUPLICATED");
            }
            if (row.createdAt().isAfter(capturedAt)) {
                capturedAt = row.createdAt();
            }
        }
        if (rows.size() != 2 || sourceRuns.size() != 1 || selections.size() != 1
            || captures.size() != 1
            || selectionHashes.size() != 1 || receiptSetHashes.size() != 1
            || rows.stream().map(LedgerArtifact::artifactId).distinct().count() != rows.size()) {
            throw new SecurityException("J7_RELEASE_LEDGER_PROVENANCE_AMBIGUOUS");
        }
        boolean sourceConsistent = sourceArtifactsConsistent(source, selectedValues);
        for (LedgerArtifact row : rows) {
            ArtifactContract artifactContract = contract.byType(row.artifactType());
            ArtifactAssessment assessment = assessArtifact(
                source, row.artifactType(), row.payloadJson(), query.scope(),
                row.selectionSessionId(), query.asOf());
            assessment = finalizeSourceAssessment(
                source, row.artifactType(), artifactContract, assessment,
                selectedValues, query.scope(), sourceConsistent);
            artifacts.add(toEvidence(row, artifactContract, assessment));
        }
        String reason = types.equals(Set.of(
            contract.first().artifactType(), contract.second().artifactType()))
            ? "PRESENT" : "J7_" + source.name() + "_REQUIRED_ARTIFACT_PARTIAL";
        LedgerArtifact first = rows.getFirst();
        JourneyEvidenceBundle draft = new JourneyEvidenceBundle(
            source,
            stableUuid("j7-bundle", first.selectionId(), source, first.sourceRunId()),
            hashing.scopeBindingHash(query.scope()),
            sourceWatermark(
                first.selectionId(), first.selectionHash(),
                first.sourceRunId(), first.runReceiptSetHash()),
            artifacts,
            capturedAt,
            ZERO_SHA256);
        JourneyEvidenceBundle bundle = new JourneyEvidenceBundle(
            draft.source(), draft.bundleId(), draft.releaseBindingHash(), draft.sourceWatermark(),
            draft.artifacts(), draft.capturedAt(), hashing.bundleHash(draft));
        return new EvidenceReadResult(source, ReadStatus.PRESENT, bundle, query.asOf(), reason);
    }

    boolean sourceArtifactsConsistent(
        JourneySource source,
        Map<String, JsonNode> values
    ) {
        return switch (source) {
            case J1_REQUIREMENTS -> j1ArtifactsConsistent(
                values.get("j1.coverage-matrix"), values.get("j1.tms-publish-receipt"));
            case J2_REGRESSION -> {
                JsonNode assessment = values.get("j2.regression-plan").path("assessment");
                JsonNode receipt = values.get("j2.ci-run-receipt").path("receipt");
                JsonNode binding = receipt.path("binding");
                Set<String> selected = selectedTestIds(
                    assessment.path("plan").path("selectedTests"));
                Set<String> executed = textSet(receipt.path("executedTestIds"));
                yield sameText(assessment.path("assessmentHash"), binding.path("assessmentHash"))
                    && sameText(assessment.path("plan").path("planHash"),
                        binding.path("regressionPlanHash"))
                    && sameText(assessment.path("plan").path("selectedTestSetHash"),
                        binding.path("selectedTestSetHash"))
                    && sameText(assessment.path("diff").path("snapshotHash"),
                        binding.path("diffSnapshotHash"))
                    && sameText(assessment.path("diff").path("base").path("commitHash"),
                        binding.path("baseCommit"))
                    && sameText(assessment.path("diff").path("head").path("commitHash"),
                        binding.path("headCommit"))
                    && sameText(assessment.path("journeyId"), receipt.path("journeyId"))
                    && selected != null && selected.equals(executed);
            }
            case J3_DEFECT_RETEST -> {
                JsonNode root = values.get("j3.root-cause").path("snapshot");
                JsonNode retest = values.get("j3.retest-receipt").path("snapshot");
                yield sameText(root.path("journeyId"), retest.path("journeyId"))
                    && root.path("scope").equals(retest.path("scope"))
                    && root.path("analysis").equals(retest.path("analysis"))
                    && root.path("originalRun").equals(retest.path("originalRun"))
                    && sameText(root.path("analysis").path("originalRunReceiptHash"),
                        root.path("originalRun").path("receiptHash"))
                    && sameText(retest.path("retestReceipt").path("fixedCommitHash"),
                        retest.path("retestReceipt").path("runReceipt")
                            .path("binding").path("commitHash"))
                    && sameText(retest.path("retestReceipt").path("defectReceiptHash"),
                        retest.path("defectReceipt").path("receiptHash"))
                    && sameText(retest.path("retestReceipt").path("runReceipt")
                            .path("binding").path("sourceHash"),
                        retest.path("defectReceipt").path("receiptHash"));
            }
            case J4_EXPLORATORY_UI -> {
                JsonNode browser = values.get("j4.browser-artifacts");
                JsonNode reviewed = values.get("j4.findings");
                JsonNode findings = reviewed.path("findings");
                yield "j4-browser-artifacts-v2".equals(textValue(browser, "schemaVersion"))
                    && "j4-reviewed-findings-v2".equals(
                        textValue(reviewed, "schemaVersion"))
                    && sameText(browser.path("deploymentRevision"),
                        reviewed.path("deploymentRevision"))
                    && sameText(browser.path("deploymentEvidenceHash"),
                        reviewed.path("deploymentEvidenceHash"))
                    && sameText(browser.path("runHash"), findings.path("runHash"))
                    && sameText(browser.path("traceHash"), findings.path("traceHash"));
            }
            case J5_SECURITY -> {
                JsonNode sandbox = values.get("j5.security-sandbox-receipt");
                JsonNode findings = values.get("j5.security-findings").path("assessment");
                JsonNode snapshot = sandbox.path("snapshot");
                JsonNode receipt = sandbox.path("receipt");
                Set<String> planned = scenarioIds(snapshot.path("plan").path("scenarios"));
                Set<String> executed = textSet(receipt.path("executedScenarioIds"));
                Set<String> results = scenarioResultIds(receipt.path("scenarioResults"));
                Set<String> sourceFiles = fieldTextSet(
                    snapshot.path("sources").path("code").path("files"), "contentHash");
                Set<String> scannedFiles = textSet(
                    receipt.path("sastReport").path("analyzedFileHashes"));
                yield snapshot.path("assessment").equals(findings)
                    && snapshot.path("executionReceipt").equals(receipt)
                    && sameText(findings.path("planHash"), snapshot.path("plan").path("planHash"))
                    && sameText(findings.path("executionReceiptHash"), receipt.path("receiptHash"))
                    && sameText(receipt.path("binding").path("planHash"),
                        snapshot.path("plan").path("planHash"))
                    && sameText(receipt.path("binding").path("sourceBundleHash"),
                        snapshot.path("sources").path("bundleHash"))
                    && planned != null && planned.equals(executed) && planned.equals(results)
                    && sourceFiles != null && sourceFiles.equals(scannedFiles);
            }
            case J6_TEST_DATA -> values.get("j6.lifecycle-decision")
                .path("cleanupArtifact").equals(values.get("j6.cleanup-receipt"));
        };
    }

    private boolean j1ArtifactsConsistent(JsonNode coverage, JsonNode publication) {
        if (coverage == null || publication == null
            || !"j1-coverage-matrix-v2".equals(textValue(coverage, "schemaVersion"))
            || !"j1-tms-publish-receipt-v2".equals(textValue(publication, "schemaVersion"))
            || !sameText(coverage.path("requirementId"), publication.path("requirementId"))
            || !sameText(coverage.path("evidenceHash"), publication.path("coverageEvidenceHash"))
            || !coverage.path("evidenceHash").asText("")
                .equals(canonicalHashWithoutField(coverage, "evidenceHash"))) {
            return false;
        }
        Set<String> coveredCandidates = new LinkedHashSet<>();
        for (JsonNode row : coverage.path("rows")) {
            Set<String> rowCandidates = uuidTextSet(row.path("candidateCaseIds"));
            if (rowCandidates == null) return false;
            coveredCandidates.addAll(rowCandidates);
        }
        Set<String> declaredCandidates = uuidTextSet(publication.path("coverageCandidateCaseIds"));
        if (declaredCandidates == null || !coveredCandidates.equals(declaredCandidates)) return false;

        Map<String, JsonNode> operations = new LinkedHashMap<>();
        Set<String> skipped = new LinkedHashSet<>();
        for (JsonNode operation : publication.path("changeOperations")) {
            String candidate = textValue(operation, "candidateCaseId");
            String action = textValue(operation, "action");
            String target = textValue(operation, "targetTmsCaseId");
            if (!isUuid(operation.path("candidateCaseId"))
                || action == null
                || !Set.of("CREATE", "UPDATE", "SKIP_DUPLICATE").contains(action)
                || target == null
                || ("CREATE".equals(action) ? !target.isEmpty() : target.isBlank())
                || operations.put(candidate, operation) != null) {
                return false;
            }
            if ("SKIP_DUPLICATE".equals(action)) skipped.add(candidate);
        }
        if (!operations.keySet().equals(declaredCandidates)) return false;

        Set<String> bindings = new LinkedHashSet<>();
        for (JsonNode binding : publication.path("skippedDuplicateBindings")) {
            String candidate = textValue(binding, "candidateCaseId");
            JsonNode operation = operations.get(candidate);
            if (!isUuid(binding.path("candidateCaseId"))
                || !uuidValue(binding, "existingTmsCaseId")
                || !uuidValue(binding, "existingTmsProjectId")
                || !shaValue(binding, "duplicateFindingEvidenceHash")
                || !shaValue(binding, "existingTmsCaseEvidenceHash")
                || operation == null
                || !"SKIP_DUPLICATE".equals(textValue(operation, "action"))
                || !sameText(operation.path("targetTmsCaseId"), binding.path("existingTmsCaseId"))
                || !bindings.add(candidate)) {
                return false;
            }
        }
        if (!bindings.equals(skipped)) return false;

        Map<String, String> published = new LinkedHashMap<>();
        Set<String> remoteCases = new HashSet<>();
        for (JsonNode confirmation : publication.path("receipt").path("publishedCases")) {
            String candidate = textValue(confirmation, "candidateCaseId");
            String action = textValue(confirmation, "action");
            String remoteCase = textValue(confirmation, "remoteCaseId");
            JsonNode operation = operations.get(candidate);
            if (!isUuid(confirmation.path("candidateCaseId"))
                || action == null
                || !Set.of("CREATE", "UPDATE").contains(action)
                || operation == null || !action.equals(textValue(operation, "action"))
                || remoteCase == null || remoteCase.isBlank() || !remoteCases.add(remoteCase)
                || published.put(candidate, action) != null) {
                return false;
            }
        }
        Set<String> expectedPublished = new LinkedHashSet<>(declaredCandidates);
        expectedPublished.removeAll(skipped);
        return published.keySet().equals(expectedPublished);
    }

    private ArtifactAssessment finalizeSourceAssessment(
        JourneySource source,
        String artifactType,
        ArtifactContract contract,
        ArtifactAssessment assessment,
        Map<String, JsonNode> values,
        ReleaseScope scope,
        boolean sourceConsistent
    ) {
        if (!sourceConsistent) {
            return assessed(contract, SignalState.UNKNOWN,
                "SOURCE_ARTIFACTS_CONTRADICTORY", RevisionBinding.NONE);
        }
        if (!sourceRevisionProven(source, values, scope)) {
            return assessment;
        }
        RevisionBinding binding = switch (source) {
            case J1_REQUIREMENTS, J6_TEST_DATA -> RevisionBinding.SELECTION_CAPTURE;
            case J2_REGRESSION -> RevisionBinding.DIRECT;
            case J3_DEFECT_RETEST -> "j3.root-cause".equals(artifactType)
                ? RevisionBinding.DERIVED : RevisionBinding.DIRECT;
            case J5_SECURITY -> "j5.security-findings".equals(artifactType)
                ? RevisionBinding.DERIVED : RevisionBinding.DIRECT;
            case J4_EXPLORATORY_UI -> RevisionBinding.DIRECT;
        };
        return new ArtifactAssessment(
            assessment.conclusionState(), assessment.reasonCode(), binding);
    }

    ArtifactAssessment finalizeSourceAssessment(
        JourneySource source,
        String artifactType,
        ArtifactAssessment assessment,
        Map<String, JsonNode> values,
        ReleaseScope scope
    ) {
        ArtifactContract contract = SOURCE_CONTRACTS.get(source).byType(artifactType);
        return finalizeSourceAssessment(
            source, artifactType, contract, assessment, values, scope,
            sourceArtifactsConsistent(source, values));
    }

    private boolean sourceRevisionProven(
        JourneySource source,
        Map<String, JsonNode> values,
        ReleaseScope scope
    ) {
        return switch (source) {
            case J1_REQUIREMENTS, J6_TEST_DATA -> true;
            case J2_REGRESSION -> exactRevision(values.get("j2.regression-plan")
                    .path("assessment").path("diff").path("head").path("commitHash"),
                    scope.sourceRevision())
                && exactRevision(values.get("j2.ci-run-receipt")
                    .path("receipt").path("binding").path("headCommit"), scope.sourceRevision());
            case J3_DEFECT_RETEST -> exactRevision(values.get("j3.retest-receipt")
                    .path("snapshot").path("retestReceipt").path("fixedCommitHash"),
                    scope.sourceRevision())
                && exactRevision(values.get("j3.retest-receipt")
                    .path("snapshot").path("retestReceipt").path("runReceipt")
                    .path("binding").path("commitHash"), scope.sourceRevision());
            case J5_SECURITY -> exactRevision(values.get("j5.security-sandbox-receipt")
                .path("snapshot").path("sources").path("code").path("commitHash"),
                scope.sourceRevision());
            case J4_EXPLORATORY_UI -> exactRevision(values.get("j4.browser-artifacts")
                    .path("deploymentRevision"), scope.sourceRevision())
                && exactRevision(values.get("j4.findings")
                    .path("deploymentRevision"), scope.sourceRevision())
                && shaValue(values.get("j4.browser-artifacts"), "deploymentEvidenceHash")
                && shaValue(values.get("j4.findings"), "deploymentEvidenceHash")
                && sameText(values.get("j4.browser-artifacts")
                        .path("deploymentEvidenceHash"),
                    values.get("j4.findings").path("deploymentEvidenceHash"));
        };
    }

    private Set<String> selectedTestIds(JsonNode selectedTests) {
        return fieldTextSet(selectedTests, "testId");
    }

    private Set<String> scenarioIds(JsonNode scenarios) {
        return fieldTextSet(scenarios, "scenarioId");
    }

    private Set<String> scenarioResultIds(JsonNode results) {
        return fieldTextSet(results, "scenarioId");
    }

    private Set<String> fieldTextSet(JsonNode array, String field) {
        if (array == null || !array.isArray()) return null;
        Set<String> result = new LinkedHashSet<>();
        for (JsonNode item : array) {
            String value = textValue(item, field);
            if (value == null || value.isBlank() || !result.add(value)) return null;
        }
        return result;
    }

    private Set<String> uuidTextSet(JsonNode array) {
        if (array == null || !array.isArray()) return null;
        Set<String> result = new LinkedHashSet<>();
        for (JsonNode item : array) {
            if (!isUuid(item) || !result.add(item.asText())) return null;
        }
        return result;
    }

    String canonicalHashWithoutField(JsonNode value, String field) {
        try {
            ObjectMapper canonical = mapper.copy()
                .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
            @SuppressWarnings("unchecked")
            Map<String, Object> material = canonical.convertValue(value, LinkedHashMap.class);
            if (material.remove(field) == null) return null;
            return sha256(canonical.writeValueAsString(material));
        } catch (RuntimeException error) {
            return null;
        } catch (Exception error) {
            return null;
        }
    }

    private EvidenceArtifact toEvidence(
        LedgerArtifact row,
        ArtifactContract contract,
        ArtifactAssessment assessment
    ) {
        List<QualitySignal> signals = new ArrayList<>();
        signals.add(knownSignal(
            contract.operationSignalId(), contract.operationFactKey(), contract.dimension(),
            SignalState.PASS, SignalSeverity.INFO, row.contentHash()));
        signals.add(assessment.revisionBound()
            ? knownSignal(
                contract.revisionSignalId(), assessment.revisionBinding().factKey,
                contract.dimension(), SignalState.PASS, SignalSeverity.HIGH,
                sha256(row.boundSourceRevision()))
            : unknownSignal(
                contract.revisionSignalId(),
                "J7_" + contract.kind().source().name() + "_SOURCE_REVISION_NOT_PROVEN",
                contract.dimension(), SignalSeverity.HIGH, row.contentHash()));
        signals.add(assessment.conclusionState() == SignalState.UNKNOWN
            ? unknownSignal(
                contract.conclusionSignalId(), contract.conclusionFactKey(),
                contract.dimension(), contract.conclusionSeverity(), row.contentHash())
            : knownSignal(
                contract.conclusionSignalId(), contract.conclusionFactKey(),
                contract.dimension(), assessment.conclusionState(),
                contract.conclusionSeverity(), row.contentHash()));
        EvidenceVersion versionDraft = new EvidenceVersion(
            1, "workspace-step-artifact", 1, 1L, row.contentHash(), ZERO_SHA256);
        EvidenceVersion version = new EvidenceVersion(
            versionDraft.schemaVersion(), versionDraft.contractId(),
            versionDraft.contractVersion(), versionDraft.recordVersion(),
            versionDraft.contentHash(), hashing.versionHash(versionDraft));
        boolean unknown = signals.stream().anyMatch(signal -> signal.state() == SignalState.UNKNOWN);
        boolean failed = signals.stream().anyMatch(signal -> signal.state() == SignalState.FAIL);
        boolean warning = signals.stream().anyMatch(signal -> signal.state() == SignalState.WARN);
        return new EvidenceArtifact(
            row.artifactId(), contract.kind(),
            "evidence://immutable/workspace-execution/" + row.artifactId() + "/" + row.contentHash(),
            version, EvidenceIntegrity.VERIFIED,
            failed ? EvidenceEvaluation.FAILED
                : unknown ? EvidenceEvaluation.UNKNOWN
                : warning ? EvidenceEvaluation.WARNING : EvidenceEvaluation.PASSED,
            row.createdAt(), row.createdAt().plus(EVIDENCE_LIFETIME), signals);
    }

    private QualitySignal knownSignal(
        String signalId,
        String factKey,
        QualityDimension dimension,
        SignalState state,
        SignalSeverity severity,
        String observedHash
    ) {
        int actual = state == SignalState.PASS ? 10_000
            : state == SignalState.WARN ? 5_000 : 0;
        long numerator = state == SignalState.PASS ? 1L : 0L;
        return new QualitySignal(
            signalId, factKey, dimension, state, severity,
            numerator, 1L, actual, 10_000, observedHash);
    }

    private QualitySignal unknownSignal(
        String signalId,
        String factKey,
        QualityDimension dimension,
        SignalSeverity severity,
        String observedHash
    ) {
        return new QualitySignal(
            signalId, factKey, dimension, SignalState.UNKNOWN, severity,
            0L, 0L, null, null, observedHash);
    }

    private void validateLedgerArtifact(
        JourneySource source,
        EvidenceQuery query,
        LedgerArtifact row
    ) {
        ReleaseScope scope = query.scope();
        String expectedRoute = expectedRoute(source);
        if (row.contentSize() < 0
            || row.contentSize() != row.payloadJson().getBytes(StandardCharsets.UTF_8).length
            || !row.contentHash().equals(sha256(row.payloadJson()))
            || !row.receiptDigest().equals(sha256(row.receiptJson()))
            || !row.stepInputHash().equals(sha256(row.stepInputPayloadJson()))
            || !row.selectionHash().equals(row.boundSelectionHash())
            || !row.runReceiptSetHash().equals(row.currentRunReceiptSetHash())) {
            throw new SecurityException("J7_RELEASE_LEDGER_HASH_INVALID");
        }
        if (!scope.workspaceId().equals(row.selectionWorkspaceId())
            || !scope.taskBoardId().equals(row.selectionBoardId())
            || !scope.taskId().equals(row.selectionTaskId())
            || !scope.tenantId().equals(row.selectionTenantId())
            || !scope.projectId().equals(row.selectionProjectId())
            || !scope.sourceRevision().equals(row.boundSourceRevision())
            || !expectedRoute.equals(row.boundRouteJourney())
            || !"ROUTE".equals(row.sourceRunExecutionKind())
            || !expectedRoute.equals(row.sourceRunRouteJourney())
            || !row.selectionBoardId().equals(row.sourceRunBoardId())
            || !row.selectionTenantId().equals(row.sourceRunTenantId())
            || !row.selectionProjectId().equals(row.sourceRunProjectId())
            || !row.selectionSessionId().equals(row.sourceRunSessionId())
            || !row.selectionBoardId().equals(row.sourceTaskBoardId())
            || !"SUCCEEDED".equals(row.sourceTaskStatus())) {
            throw new SecurityException("J7_RELEASE_LEDGER_SCOPE_INVALID");
        }
        if (!row.selectionWorkspaceId().equals(row.artifactWorkspaceId())
            || !row.selectionBoardId().equals(row.artifactBoardId())
            || !row.sourceRunId().equals(row.artifactRunId())
            || !row.sourceStepId().equals(row.artifactStepId())
            || !row.sourceTaskId().equals(row.artifactTaskId())
            || !row.selectionTenantId().equals(row.artifactTenantId())
            || !row.selectionProjectId().equals(row.artifactProjectId())
            || !row.selectionSessionId().equals(row.artifactSessionId())
            || !row.sourceRunId().equals(row.receiptRunId())
            || !row.sourceStepId().equals(row.receiptStepId())
            || !row.sourceTaskId().equals(row.receiptTaskId())
            || !row.selectionBoardId().equals(row.receiptBoardId())
            || !row.sourceTaskClaimVersion().equals(row.receiptFencingToken())
            || !row.stepCapabilityId().equals(row.receiptCapabilityId())
            || !row.stepCapabilityVersion().equals(row.receiptCapabilityVersion())
            || !row.stepInputHash().equals(row.receiptInputHash())
            || !"SUCCEEDED".equals(row.receiptOutcome())
            || row.receiptExitCode() != 0
            || row.sourceRunStartedAt().isAfter(row.createdAt())
            || row.createdAt().isAfter(row.verifiedAt())
            || row.verifiedAt().isAfter(query.asOf())) {
            throw new SecurityException("J7_RELEASE_LEDGER_PROVENANCE_INVALID");
        }

        JsonNode wrapper = parse(row.payloadJson());
        JsonNode receipt = parse(row.receiptJson());
        JsonNode claims = parse(row.artifactsJson());
        if (!wrapper.isObject() || !fields(wrapper).equals(WRAPPER_FIELDS)
            || !WRAPPER_SCHEMA.equals(textValue(wrapper, "schemaVersion"))
            || !row.artifactType().equals(textValue(wrapper, "artifactType"))
            || !nonBlankText(wrapper, "summary")
            || !wrapper.path("value").isObject()) {
            throw new SecurityException("J7_RELEASE_LEDGER_DOCUMENT_INVALID");
        }
        validateReceiptDocument(row, receipt, claims);
    }

    private void validateReceiptDocument(
        LedgerArtifact row,
        JsonNode receipt,
        JsonNode claims
    ) {
        Long fencingToken = longValue(receipt, "fencingToken");
        Integer exitCode = integerValue(receipt, "exitCode");
        Instant encodedVerifiedAt = instant(receipt, "verifiedAt");
        if (!receipt.isObject() || !fields(receipt).equals(RECEIPT_FIELDS)
            || !"1.0".equals(textValue(receipt, "schemaVersion"))
            || !sameUuid(row.receiptId(), receipt, "receiptId")
            || !sameUuid(row.selectionWorkspaceId(), receipt, "workspaceId")
            || !sameUuid(row.receiptBoardId(), receipt, "boardId")
            || !sameUuid(row.receiptRunId(), receipt, "runId")
            || !sameUuid(row.receiptStepId(), receipt, "stepId")
            || !sameUuid(row.receiptTaskId(), receipt, "taskId")
            || !row.selectionTenantId().equals(textValue(receipt, "tenantId"))
            || !sameUuid(row.selectionProjectId(), receipt, "projectId")
            || !sameUuid(row.selectionSessionId(), receipt, "sessionId")
            || !row.receiptWorkerId().equals(textValue(receipt, "workerId"))
            || fencingToken == null || !row.receiptFencingToken().equals(fencingToken)
            || fencingToken < 0
            || !row.receiptCapabilityId().equals(textValue(receipt, "capabilityId"))
            || !row.receiptCapabilityVersion().equals(textValue(receipt, "capabilityVersion"))
            || !row.receiptInputHash().equals(textValue(receipt, "inputHash"))
            || !row.receiptOutputHash().equals(textValue(receipt, "outputHash"))
            || !row.receiptOutcome().equals(textValue(receipt, "outcome"))
            || exitCode == null || exitCode != row.receiptExitCode()
            || !TRUSTED_RECEIPT_VERIFIER.equals(row.verifierId())
            || !row.verifierId().equals(textValue(receipt, "verifierId"))
            || !row.verificationEvidenceHash().equals(
                textValue(receipt, "verificationEvidenceHash"))
            || encodedVerifiedAt == null
            || !sameDatabaseInstant(row.verifiedAt(), encodedVerifiedAt)
            || !claims.isArray() || claims.isEmpty() || claims.size() > 256
            || !receipt.path("artifacts").equals(claims)) {
            throw new SecurityException("J7_RELEASE_LEDGER_RECEIPT_INVALID");
        }

        var capability = WorkspaceRouteCapabilities.find(row.receiptCapabilityId())
            .filter(value -> Integer.toString(value.version())
                .equals(row.receiptCapabilityVersion()))
            .orElseThrow(() -> new SecurityException(
                "J7_RELEASE_LEDGER_RECEIPT_CAPABILITY_UNTRUSTED"));
        Set<UUID> claimIds = new HashSet<>();
        List<String> evidenceBindings = new ArrayList<>();
        int matching = 0;
        boolean outputBacked = false;
        for (JsonNode claim : claims) {
            Long size = longValue(claim, "size");
            UUID artifactId = uuid(claim, "artifactId");
            String artifactType = textValue(claim, "artifactType");
            String contentHash = textValue(claim, "contentHash");
            String verificationId = textValue(claim, "verificationId");
            if (!claim.isObject() || !fields(claim).equals(RECEIPT_CLAIM_FIELDS)
                || artifactId == null || !claimIds.add(artifactId)
                || artifactType == null
                || !artifactType.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,159}")
                || contentHash == null || !contentHash.matches("[0-9a-f]{64}")
                || size == null || size < 0
                || verificationId == null || verificationId.isBlank()
                || verificationId.length() > 160
                || !("workspace-artifact:" + artifactId).equals(verificationId)) {
                throw new SecurityException("J7_RELEASE_LEDGER_CLAIM_INVALID");
            }
            evidenceBindings.add(artifactId + ":" + contentHash);
            outputBacked = outputBacked || row.receiptOutputHash().equals(contentHash);
            if (row.artifactId().equals(artifactId)
                && row.artifactType().equals(artifactType)
                && row.contentHash().equals(contentHash)
                && row.contentSize() == size) {
                matching++;
            }
        }
        if (matching != 1 || !outputBacked) {
            throw new SecurityException("J7_RELEASE_LEDGER_CLAIM_NOT_EXACT");
        }
        String expectedEvidenceHash = sha256(String.join("|",
            TRUSTED_RECEIPT_VERIFIER,
            capability.versionedId(),
            row.receiptId().toString(),
            row.selectionWorkspaceId().toString(),
            row.receiptBoardId().toString(),
            row.receiptRunId().toString(),
            row.receiptStepId().toString(),
            row.receiptTaskId().toString(),
            row.selectionTenantId(),
            row.selectionProjectId().toString(),
            row.selectionSessionId().toString(),
            row.receiptInputHash(),
            row.receiptOutputHash(),
            String.join(",", evidenceBindings)));
        if (!expectedEvidenceHash.equals(row.verificationEvidenceHash())) {
            throw new SecurityException("J7_RELEASE_LEDGER_VERIFIER_EVIDENCE_INVALID");
        }
    }

    /**
     * Reads only the documented value contract of the selected artifact.  This is
     * intentionally package-visible so the fail-closed mapping can be tested
     * without replacing the PostgreSQL ledger with a permissive mock.
     */
    ArtifactAssessment assessArtifact(
        JourneySource source,
        String artifactType,
        String payloadJson,
        ReleaseScope scope,
        UUID sessionId,
        Instant asOf
    ) {
        ArtifactContract contract;
        try {
            contract = SOURCE_CONTRACTS.get(Objects.requireNonNull(source, "source"))
                .byType(artifactType);
            JsonNode wrapper = parse(payloadJson);
            if (!wrapper.isObject() || !fields(wrapper).equals(WRAPPER_FIELDS)
                || !WRAPPER_SCHEMA.equals(textValue(wrapper, "schemaVersion"))
                || !artifactType.equals(textValue(wrapper, "artifactType"))
                || !wrapper.path("summary").isTextual()
                || wrapper.path("summary").asText().isBlank()
                || !wrapper.path("value").isObject()) {
                return unknownAssessment(contract, "ARTIFACT_DOCUMENT_INVALID");
            }
            JsonNode value = wrapper.path("value");
            return switch (artifactType) {
                case "j1.coverage-matrix" -> assessJ1Coverage(contract, value);
                case "j1.tms-publish-receipt" -> assessJ1Publication(contract, value, scope);
                case "j2.regression-plan" -> assessJ2Plan(contract, value, scope);
                case "j2.ci-run-receipt" -> assessJ2CiReceipt(contract, value, scope);
                case "j3.root-cause" -> assessJ3RootCause(contract, value, scope);
                case "j3.retest-receipt" -> assessJ3Retest(contract, value, scope);
                case "j4.browser-artifacts" -> assessJ4BrowserArtifacts(contract, value);
                case "j4.findings" -> assessJ4Findings(contract, value, scope);
                case "j5.security-findings" -> assessJ5Findings(contract, value);
                case "j5.security-sandbox-receipt" -> assessJ5Sandbox(contract, value, scope);
                case "j6.lifecycle-decision" -> assessJ6Decision(
                    contract, value, scope, sessionId, asOf);
                case "j6.cleanup-receipt" -> assessJ6Cleanup(
                    contract, value, scope, sessionId, asOf);
                default -> unknownAssessment(contract, "ARTIFACT_TYPE_UNSUPPORTED");
            };
        } catch (RuntimeException error) {
            SourceContract sourceContract = SOURCE_CONTRACTS.get(source);
            ArtifactContract fallback = sourceContract == null ? null : sourceContract.find(artifactType);
            if (fallback == null) {
                throw error;
            }
            return unknownAssessment(fallback, "ARTIFACT_CONTRACT_INVALID");
        }
    }

    private ArtifactAssessment assessJ1Coverage(ArtifactContract contract, JsonNode value) {
        if (!exactValue(value, "j1-coverage-matrix-v2", Set.of(
            "schemaVersion", "requirementId", "risks", "plan", "rows", "evidenceHash"))
            || !uuidValue(value, "requirementId") || !shaValue(value, "evidenceHash")
            || !value.path("evidenceHash").asText().equals(
                canonicalHashWithoutField(value, "evidenceHash"))
            || !value.path("risks").isArray() || !value.path("plan").isObject()
            || !value.path("rows").isArray()) {
            return unknownAssessment(contract, "J1_COVERAGE_SHAPE_INVALID");
        }
        JsonNode plan = value.path("plan");
        if (!uuidValue(plan, "planId")
            || !sameText(value.path("requirementId"), plan.path("requirementId"))
            || !plan.path("coverageTargets").isArray()
            || plan.path("coverageTargets").isEmpty()) {
            return unknownAssessment(contract, "J1_COVERAGE_PLAN_INVALID");
        }
        Set<String> targets = new LinkedHashSet<>();
        for (JsonNode target : plan.path("coverageTargets")) {
            if (!target.isObject() || !fields(target).equals(Set.of(
                "type", "referenceId", "depth", "reason"))
                || !enumValue(target, "type", Set.of("ACCEPTANCE_CRITERION", "RISK"))
                || !enumValue(target, "depth", Set.of("SMOKE", "NORMAL", "DEEP"))
                || !nonBlankText(target, "referenceId") || !nonBlankText(target, "reason")) {
                return unknownAssessment(contract, "J1_COVERAGE_TARGET_INVALID");
            }
            if (!targets.add(target.path("type").asText() + ":" + target.path("referenceId").asText())) {
                return unknownAssessment(contract, "J1_COVERAGE_TARGET_DUPLICATED");
            }
        }
        Set<String> covered = new LinkedHashSet<>();
        boolean knownGap = false;
        for (JsonNode row : value.path("rows")) {
            if (!row.isObject() || !fields(row).equals(Set.of(
                "targetType", "referenceId", "candidateCaseIds"))
                || !enumValue(row, "targetType", Set.of("ACCEPTANCE_CRITERION", "RISK"))
                || !nonBlankText(row, "referenceId") || !row.path("candidateCaseIds").isArray()) {
                return unknownAssessment(contract, "J1_COVERAGE_ROW_INVALID");
            }
            String key = row.path("targetType").asText() + ":" + row.path("referenceId").asText();
            if (!covered.add(key)) {
                return unknownAssessment(contract, "J1_COVERAGE_ROW_DUPLICATED");
            }
            Set<String> cases = new HashSet<>();
            for (JsonNode candidate : row.path("candidateCaseIds")) {
                if (!isUuid(candidate) || !cases.add(candidate.asText())) {
                    return unknownAssessment(contract, "J1_COVERAGE_CASE_INVALID");
                }
            }
            knownGap = knownGap || cases.isEmpty();
        }
        if (!covered.equals(targets) || knownGap) {
            return assessed(contract, SignalState.FAIL, "J1_COVERAGE_GAP_CONFIRMED", false);
        }
        return assessed(contract, SignalState.PASS, "J1_COVERAGE_CONFIRMED", false);
    }

    private ArtifactAssessment assessJ1Publication(
        ArtifactContract contract,
        JsonNode value,
        ReleaseScope scope
    ) {
        if (!exactValue(value, "j1-tms-publish-receipt-v2", Set.of(
            "schemaVersion", "requirementId", "coverageEvidenceHash",
            "coverageCandidateCaseIds", "candidatesHash", "changeSetHash",
            "reviewEvidenceHash", "changeOperations", "skippedDuplicateBindings", "receipt"))
            || !uuidValue(value, "requirementId")
            || !shaValue(value, "coverageEvidenceHash") || !shaValue(value, "candidatesHash")
            || !shaValue(value, "changeSetHash") || !shaValue(value, "reviewEvidenceHash")
            || uuidTextSet(value.path("coverageCandidateCaseIds")) == null
            || value.path("coverageCandidateCaseIds").isEmpty()
            || !value.path("changeOperations").isArray()
            || !value.path("skippedDuplicateBindings").isArray()) {
            return unknownAssessment(contract, "J1_PUBLICATION_SHAPE_INVALID");
        }
        Set<String> operationIds = new LinkedHashSet<>();
        Set<String> skippedIds = new LinkedHashSet<>();
        for (JsonNode operation : value.path("changeOperations")) {
            String action = textValue(operation, "action");
            String target = textValue(operation, "targetTmsCaseId");
            if (!operation.isObject() || !fields(operation).equals(Set.of(
                "candidateCaseId", "action", "targetTmsCaseId", "reason"))
                || !uuidValue(operation, "candidateCaseId")
                || action == null
                || !Set.of("CREATE", "UPDATE", "SKIP_DUPLICATE").contains(action)
                || target == null || ("CREATE".equals(action) ? !target.isEmpty() : target.isBlank())
                || !nonBlankText(operation, "reason")
                || !operationIds.add(operation.path("candidateCaseId").asText())) {
                return unknownAssessment(contract, "J1_PUBLICATION_OPERATION_INVALID");
            }
            if ("SKIP_DUPLICATE".equals(action)) {
                skippedIds.add(operation.path("candidateCaseId").asText());
            }
        }
        if (!operationIds.equals(uuidTextSet(value.path("coverageCandidateCaseIds")))) {
            return unknownAssessment(contract, "J1_PUBLICATION_OPERATION_SET_INVALID");
        }
        Set<String> bindingIds = new LinkedHashSet<>();
        for (JsonNode binding : value.path("skippedDuplicateBindings")) {
            if (!binding.isObject() || !fields(binding).equals(Set.of(
                "candidateCaseId", "existingTmsCaseId", "existingTmsProjectId",
                "duplicateFindingEvidenceHash", "existingTmsCaseEvidenceHash"))
                || !uuidValue(binding, "candidateCaseId")
                || !uuidValue(binding, "existingTmsCaseId")
                || !scope.projectId().toString().equals(textValue(binding, "existingTmsProjectId"))
                || !shaValue(binding, "duplicateFindingEvidenceHash")
                || !shaValue(binding, "existingTmsCaseEvidenceHash")
                || !bindingIds.add(binding.path("candidateCaseId").asText())) {
                return unknownAssessment(contract, "J1_PUBLICATION_DUPLICATE_BINDING_INVALID");
            }
        }
        if (!bindingIds.equals(skippedIds)) {
            return unknownAssessment(contract, "J1_PUBLICATION_DUPLICATE_SET_INVALID");
        }
        JsonNode receipt = value.path("receipt");
        Set<String> expected = Set.of(
            "receiptId", "publicationId", "journeyId", "changeSetId", "idempotencyKey",
            "requestHash", "serverId", "serverReceiptId", "publishedCases", "confirmedAt");
        if (!receipt.isObject() || !fields(receipt).equals(expected)
            || !uuidValue(receipt, "receiptId") || !uuidValue(receipt, "publicationId")
            || !uuidValue(receipt, "journeyId") || !uuidValue(receipt, "changeSetId")
            || !nonBlankText(receipt, "idempotencyKey") || !shaValue(receipt, "requestHash")
            || !nonBlankText(receipt, "serverId") || !nonBlankText(receipt, "serverReceiptId")
            || !instantValue(receipt, "confirmedAt") || !receipt.path("publishedCases").isArray()) {
            return unknownAssessment(contract, "J1_PUBLICATION_RECEIPT_INVALID");
        }
        Set<String> candidateIds = new HashSet<>();
        Set<String> remoteIds = new HashSet<>();
        for (JsonNode published : receipt.path("publishedCases")) {
            if (!published.isObject() || !fields(published).equals(Set.of(
                "candidateCaseId", "action", "remoteCaseId", "remoteRevision"))
                || !uuidValue(published, "candidateCaseId")
                || !enumValue(published, "action", Set.of("CREATE", "UPDATE"))
                || !nonBlankText(published, "remoteCaseId")
                || !nonBlankText(published, "remoteRevision")
                || !candidateIds.add(published.path("candidateCaseId").asText())
                || !remoteIds.add(published.path("remoteCaseId").asText())) {
                return unknownAssessment(contract, "J1_PUBLICATION_CONFIRMATION_INVALID");
            }
        }
        return assessed(contract, SignalState.PASS, "J1_TMS_PUBLICATION_CONFIRMED", false);
    }

    private ArtifactAssessment assessJ2Plan(
        ArtifactContract contract,
        JsonNode value,
        ReleaseScope scope
    ) {
        if (!exactValue(value, "j2-regression-plan-v1", Set.of("schemaVersion", "assessment"))) {
            return unknownAssessment(contract, "J2_PLAN_SHAPE_INVALID");
        }
        JsonNode assessment = value.path("assessment");
        JsonNode diff = assessment.path("diff");
        JsonNode impact = assessment.path("impact");
        JsonNode affected = assessment.path("affectedTests");
        JsonNode plan = assessment.path("plan");
        JsonNode evaluation = assessment.path("evaluation");
        boolean revision = exactRevision(
            diff.path("head").path("commitHash"), scope.sourceRevision());
        if (!assessment.isObject() || !uuidValue(assessment, "workspaceId")
            || !uuidValue(assessment, "journeyId") || !shaValue(assessment, "assessmentHash")
            || !scope.workspaceId().toString().equals(assessment.path("workspaceId").asText())
            || !diff.isObject() || !shaValue(diff, "snapshotHash")
            || !revisionValue(diff.path("base"), "commitHash")
            || !revisionValue(diff.path("head"), "commitHash")
            || !impact.isObject() || !shaValue(impact, "impactHash")
            || !affected.isObject() || !shaValue(affected, "testSetHash")
            || !plan.isObject() || !shaValue(plan, "diffSnapshotHash")
            || !shaValue(plan, "impactHash") || !shaValue(plan, "affectedTestSetHash")
            || !shaValue(plan, "selectedTestSetHash") || !shaValue(plan, "planHash")
            || !evaluation.isObject() || !shaValue(evaluation, "evaluationHash")
            || !sameText(diff.path("snapshotHash"), plan.path("diffSnapshotHash"))
            || !sameText(impact.path("impactHash"), plan.path("impactHash"))
            || !sameText(affected.path("testSetHash"), plan.path("affectedTestSetHash"))
            || !enumValue(plan, "status", Set.of("READY", "NOT_EVALUATED"))
            || !enumValue(evaluation, "status", Set.of("PASSED", "FAILED", "NOT_EVALUATED"))
            || !plan.path("selectedTests").isArray()
            || selectedTestIds(plan.path("selectedTests")) == null) {
            return assessed(contract, SignalState.UNKNOWN, "J2_PLAN_FIELDS_INVALID", revision);
        }
        String planStatus = plan.path("status").asText();
        String evaluationStatus = evaluation.path("status").asText();
        if ("NOT_EVALUATED".equals(planStatus) || "NOT_EVALUATED".equals(evaluationStatus)) {
            return assessed(contract, SignalState.UNKNOWN, "J2_PLAN_NOT_EVALUATED", revision);
        }
        Integer recall = measuredBasisPoints(evaluation.path("recall"));
        Integer precision = measuredBasisPoints(evaluation.path("precision"));
        Integer targetRecall = integerValue(evaluation, "targetRecallBasisPoints");
        Integer targetPrecision = integerValue(evaluation, "targetPrecisionBasisPoints");
        if (!"READY".equals(planStatus) || plan.path("selectedTests").isEmpty()
            || recall == null || precision == null || targetRecall == null || targetPrecision == null
            || !basisPoints(recall) || !basisPoints(precision)
            || !basisPoints(targetRecall) || !basisPoints(targetPrecision)) {
            return assessed(contract, SignalState.UNKNOWN, "J2_PLAN_CONCLUSION_INVALID", revision);
        }
        boolean targetsMet = recall >= targetRecall && precision >= targetPrecision;
        if ("PASSED".equals(evaluationStatus) && targetsMet) {
            return assessed(contract, SignalState.PASS, "J2_REGRESSION_TARGETS_CONFIRMED", revision);
        }
        if ("FAILED".equals(evaluationStatus) && !targetsMet) {
            return assessed(contract, SignalState.FAIL, "J2_REGRESSION_TARGETS_FAILED", revision);
        }
        return assessed(contract, SignalState.UNKNOWN, "J2_PLAN_CONCLUSION_CONTRADICTORY", revision);
    }

    private ArtifactAssessment assessJ2CiReceipt(
        ArtifactContract contract,
        JsonNode value,
        ReleaseScope scope
    ) {
        if (!exactValue(value, "j2-ci-run-receipt-v1", Set.of("schemaVersion", "receipt"))) {
            return unknownAssessment(contract, "J2_CI_RECEIPT_SHAPE_INVALID");
        }
        JsonNode receipt = value.path("receipt");
        JsonNode binding = receipt.path("binding");
        JsonNode handle = receipt.path("handle");
        boolean revision = exactRevision(binding.path("headCommit"), scope.sourceRevision());
        if (!receipt.isObject() || !binding.isObject()
            || !uuidValue(receipt, "receiptId") || !uuidValue(receipt, "journeyId")
            || !shaValue(receipt, "resultDigest") || !shaValue(receipt, "receiptHash")
            || !uuidValue(binding, "workspaceId")
            || !scope.workspaceId().toString().equals(binding.path("workspaceId").asText())
            || !shaValue(binding, "diffSnapshotHash")
            || !revisionValue(binding, "baseCommit") || !revisionValue(binding, "headCommit")
            || !shaValue(binding, "assessmentHash")
            || !shaValue(binding, "regressionPlanHash")
            || !shaValue(binding, "selectedTestSetHash")
            || !shaValue(binding, "approvalTargetHash")
            || !shaValue(binding, "approvalHash")
            || !shaValue(binding, "ciConfigurationHash")
            || !shaValue(binding, "bindingHash")
            || !handle.isObject() || !shaValue(handle, "requestBindingHash")
            || !sameText(handle.path("requestBindingHash"), binding.path("bindingHash"))
            || !enumValue(receipt, "outcome", Set.of(
                "SUCCEEDED", "FAILED", "CANCELLED", "TIMED_OUT"))
            || integerValue(receipt, "exitCode") == null
            || textSet(receipt.path("executedTestIds")) == null) {
            return assessed(contract, SignalState.UNKNOWN, "J2_CI_RECEIPT_FIELDS_INVALID", revision);
        }
        String outcome = receipt.path("outcome").asText();
        int exitCode = receipt.path("exitCode").intValue();
        if ("SUCCEEDED".equals(outcome)) {
            if (exitCode != 0 || receipt.path("executedTestIds").isEmpty()) {
                return assessed(contract, SignalState.UNKNOWN, "J2_CI_SUCCESS_CONTRADICTORY", revision);
            }
            return assessed(contract, SignalState.PASS, "J2_CI_SUCCESS_CONFIRMED", revision);
        }
        return assessed(contract, SignalState.FAIL, "J2_CI_FAILURE_CONFIRMED", revision);
    }

    private ArtifactAssessment assessJ3RootCause(
        ArtifactContract contract,
        JsonNode value,
        ReleaseScope scope
    ) {
        if (!exactValue(value, "j3-root-cause-snapshot-v1", Set.of("schemaVersion", "snapshot"))) {
            return unknownAssessment(contract, "J3_ROOT_CAUSE_SHAPE_INVALID");
        }
        JsonNode snapshot = value.path("snapshot");
        JsonNode analysis = snapshot.path("analysis");
        JsonNode rootCause = analysis.path("rootCause");
        JsonNode originalRun = snapshot.path("originalRun");
        boolean revision = false;
        if (!uuidValue(snapshot, "journeyId")
            || !matchesTenantProjectWorkspace(snapshot.path("scope"), scope)
            || !enumValue(snapshot, "stage", Set.of("ANALYZED"))
            || !shaValue(snapshot, "snapshotHash")
            || !shaValue(originalRun, "receiptHash")
            || !revisionValue(originalRun.path("binding"), "commitHash")
            || !shaValue(analysis, "analysisHash")
            || !shaValue(analysis, "originalRunReceiptHash")
            || !sameText(analysis.path("originalRunReceiptHash"), originalRun.path("receiptHash"))
            || !enumValue(analysis, "status", Set.of("READY", "NOT_EVALUATED"))) {
            return assessed(contract, SignalState.UNKNOWN, "J3_ROOT_CAUSE_SCOPE_OR_STATUS_INVALID", revision);
        }
        if ("NOT_EVALUATED".equals(analysis.path("status").asText())) {
            return assessed(contract, SignalState.UNKNOWN, "J3_ROOT_CAUSE_NOT_EVALUATED", revision);
        }
        Integer confidence = integerValue(rootCause, "confidenceBasisPoints");
        if (!rootCause.isObject()
            || !enumValue(rootCause, "status", Set.of("ESTABLISHED", "NOT_EVALUATED"))
            || !enumValue(rootCause, "cause", Set.of(
                "PRODUCT_CODE", "TEST_CODE", "TEST_DATA", "ENVIRONMENT",
                "EXTERNAL_DEPENDENCY", "INTERMITTENT_BEHAVIOR", "UNKNOWN"))
            || !"ESTABLISHED".equals(rootCause.path("status").asText())
            || "UNKNOWN".equals(rootCause.path("cause").asText())
            || confidence == null || confidence <= 0 || confidence > 10_000) {
            return assessed(contract, SignalState.UNKNOWN, "J3_ROOT_CAUSE_CONCLUSION_INVALID", revision);
        }
        return assessed(contract, SignalState.PASS, "J3_ROOT_CAUSE_ESTABLISHED", revision);
    }

    private ArtifactAssessment assessJ3Retest(
        ArtifactContract contract,
        JsonNode value,
        ReleaseScope scope
    ) {
        if (!exactValue(value, "j3-retest-receipt-snapshot-v1", Set.of("schemaVersion", "snapshot"))) {
            return unknownAssessment(contract, "J3_RETEST_SHAPE_INVALID");
        }
        JsonNode snapshot = value.path("snapshot");
        JsonNode retest = snapshot.path("retestReceipt");
        JsonNode runReceipt = retest.path("runReceipt");
        JsonNode defectReceipt = snapshot.path("defectReceipt");
        boolean revision = exactRevision(retest.path("fixedCommitHash"), scope.sourceRevision())
            && exactRevision(runReceipt.path("binding").path("commitHash"), scope.sourceRevision());
        if (!uuidValue(snapshot, "journeyId")
            || !matchesTenantProjectWorkspace(snapshot.path("scope"), scope)
            || !shaValue(snapshot, "snapshotHash")
            || !enumValue(snapshot, "stage", Set.of("RETEST_PASSED", "RETEST_FAILED"))
            || !retest.isObject()
            || !shaValue(retest, "receiptHash") || !shaValue(retest, "defectReceiptHash")
            || !revisionValue(retest, "fixedCommitHash")
            || !shaValue(runReceipt, "receiptHash")
            || !shaValue(defectReceipt, "receiptHash")
            || !sameText(retest.path("fixedCommitHash"),
                runReceipt.path("binding").path("commitHash"))
            || !sameText(retest.path("defectReceiptHash"), defectReceipt.path("receiptHash"))
            || !sameText(runReceipt.path("binding").path("sourceHash"),
                defectReceipt.path("receiptHash"))
            || !enumValue(retest, "status", Set.of("PASSED", "FAILED"))
            || !enumValue(runReceipt, "outcome", Set.of("PASSED", "FAILED", "CANCELLED", "TIMED_OUT"))
            || integerValue(runReceipt, "exitCode") == null) {
            return assessed(contract, SignalState.UNKNOWN, "J3_RETEST_FIELDS_INVALID", revision);
        }
        boolean passed = "RETEST_PASSED".equals(snapshot.path("stage").asText())
            && "PASSED".equals(retest.path("status").asText())
            && "PASSED".equals(runReceipt.path("outcome").asText())
            && runReceipt.path("exitCode").intValue() == 0;
        boolean failed = "RETEST_FAILED".equals(snapshot.path("stage").asText())
            && "FAILED".equals(retest.path("status").asText())
            && !"PASSED".equals(runReceipt.path("outcome").asText());
        if (passed) {
            return assessed(contract, SignalState.PASS, "J3_RETEST_PASSED_CONFIRMED", revision);
        }
        if (failed) {
            return assessed(contract, SignalState.FAIL, "J3_RETEST_FAILED_CONFIRMED", revision);
        }
        return assessed(contract, SignalState.UNKNOWN, "J3_RETEST_CONCLUSION_CONTRADICTORY", revision);
    }

    private ArtifactAssessment assessJ4BrowserArtifacts(
        ArtifactContract contract,
        JsonNode value
    ) {
        if (!exactValue(value, "j4-browser-artifacts-v2", Set.of(
            "schemaVersion", "deploymentRevision", "deploymentEvidenceHash",
            "runHash", "traceHash", "artifacts"))
            || !revisionValue(value, "deploymentRevision")
            || !shaValue(value, "deploymentEvidenceHash")
            || !shaValue(value, "runHash") || !shaValue(value, "traceHash")
            || !value.path("artifacts").isArray() || value.path("artifacts").isEmpty()) {
            return unknownAssessment(contract, "J4_BROWSER_ARTIFACTS_SHAPE_INVALID");
        }
        Set<String> ids = new HashSet<>();
        for (JsonNode artifact : value.path("artifacts")) {
            Long size = longValue(artifact, "byteSize");
            if (!artifact.isObject() || !fields(artifact).equals(Set.of(
                "artifactId", "kind", "safeStorageRef", "sourceHash", "safeContentHash",
                "byteSize", "sanitizationStatus", "scannerReceiptHash", "capturedAt"))
                || !uuidValue(artifact, "artifactId")
                || !enumValue(artifact, "kind", Set.of(
                    "SCREENSHOT", "HAR", "CONSOLE", "ACCESSIBILITY"))
                || !enumValue(artifact, "sanitizationStatus", Set.of(
                    "CLEAN", "REDACTED", "BLOCKED", "UNKNOWN"))
                || !shaValue(artifact, "sourceHash") || !shaValue(artifact, "safeContentHash")
                || !proofShaValue(artifact, "scannerReceiptHash")
                || size == null || size < 0 || !instantValue(artifact, "capturedAt")
                || !ids.add(artifact.path("artifactId").asText())) {
                return unknownAssessment(contract, "J4_BROWSER_ARTIFACT_CLAIM_INVALID");
            }
            String sanitization = artifact.path("sanitizationStatus").asText();
            if (!Set.of("CLEAN", "REDACTED").contains(sanitization)
                || !safeArtifactRef(textValue(artifact, "safeStorageRef"))
                || "CLEAN".equals(sanitization)
                    && !sameText(artifact.path("sourceHash"), artifact.path("safeContentHash"))) {
                return unknownAssessment(contract, "J4_BROWSER_EVIDENCE_NOT_SAFE");
            }
        }
        return assessed(contract, SignalState.PASS, "J4_BROWSER_EVIDENCE_CONFIRMED", false);
    }

    private ArtifactAssessment assessJ4Findings(
        ArtifactContract contract,
        JsonNode value,
        ReleaseScope scope
    ) {
        if (!exactValue(value, "j4-reviewed-findings-v2", Set.of(
            "schemaVersion", "deploymentRevision", "deploymentEvidenceHash",
            "findings", "review"))
            || !revisionValue(value, "deploymentRevision")
            || !shaValue(value, "deploymentEvidenceHash")) {
            return unknownAssessment(contract, "J4_FINDINGS_SHAPE_INVALID");
        }
        JsonNode findings = value.path("findings");
        JsonNode claim = value.path("review").path("claim");
        if (!matchesWorkspaceTaskScope(findings.path("scope"), scope)
            || !matchesWorkspaceTaskScope(claim.path("scope"), scope)
            || !sameText(findings.path("packageId"), claim.path("packageId"))
            || !sameText(findings.path("runId"), claim.path("runId"))
            || !sameText(findings.path("packageHash"), claim.path("packageHash"))
            || !sameText(findings.path("runHash"), claim.path("runHash"))
            || !enumValue(findings, "state", Set.of("REVIEW_REQUIRED"))
            || !findings.path("findings").isArray() || findings.path("findings").isEmpty()
            || !claim.path("items").isArray() || claim.path("items").isEmpty()) {
            return unknownAssessment(contract, "J4_FINDINGS_BINDING_INVALID");
        }
        Map<String, String> severities = new LinkedHashMap<>();
        for (JsonNode finding : findings.path("findings")) {
            if (!uuidValue(finding, "findingId")
                || !enumValue(finding, "severity", Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL"))
                || severities.put(finding.path("findingId").asText(),
                    finding.path("severity").asText()) != null) {
                return unknownAssessment(contract, "J4_FINDING_INVALID");
            }
        }
        Set<String> reviewed = new HashSet<>();
        boolean needsEvidence = false;
        boolean blocking = false;
        boolean concern = false;
        for (JsonNode item : claim.path("items")) {
            if (!uuidValue(item, "findingId")
                || !enumValue(item, "verdict", Set.of(
                    "CONFIRMED", "REJECTED", "NEEDS_MORE_EVIDENCE"))
                || !item.path("reproducedByHuman").isBoolean()
                || !reviewed.add(item.path("findingId").asText())
                || !severities.containsKey(item.path("findingId").asText())) {
                return unknownAssessment(contract, "J4_FINDING_REVIEW_INVALID");
            }
            String verdict = item.path("verdict").asText();
            String severity = severities.get(item.path("findingId").asText());
            if ("CONFIRMED".equals(verdict) && !item.path("reproducedByHuman").booleanValue()) {
                return unknownAssessment(contract, "J4_CONFIRMED_FINDING_NOT_REPRODUCED");
            }
            needsEvidence = needsEvidence || "NEEDS_MORE_EVIDENCE".equals(verdict);
            blocking = blocking || "CONFIRMED".equals(verdict)
                && Set.of("HIGH", "CRITICAL").contains(severity);
            concern = concern || "CONFIRMED".equals(verdict)
                && Set.of("LOW", "MEDIUM").contains(severity);
        }
        if (!reviewed.equals(severities.keySet()) || needsEvidence) {
            return unknownAssessment(contract, "J4_FINDING_REVIEW_INCOMPLETE");
        }
        if (blocking) {
            return assessed(contract, SignalState.FAIL, "J4_BLOCKING_FINDING_CONFIRMED", false);
        }
        if (concern) {
            return assessed(contract, SignalState.WARN, "J4_NON_BLOCKING_FINDING_CONFIRMED", false);
        }
        return assessed(contract, SignalState.PASS, "J4_FINDINGS_REJECTED_OR_CLEAR", false);
    }

    private ArtifactAssessment assessJ5Findings(ArtifactContract contract, JsonNode value) {
        if (!exactValue(value, "j5-security-findings-v1", Set.of("schemaVersion", "assessment"))) {
            return unknownAssessment(contract, "J5_FINDINGS_SHAPE_INVALID");
        }
        JsonNode assessment = value.path("assessment");
        if (!enumValue(assessment, "status", Set.of("PASSED", "FAILED", "NOT_EVALUATED"))
            || !shaValue(assessment, "planHash")
            || !shaValue(assessment, "executionReceiptHash")
            || !shaValue(assessment, "assessmentHash")
            || !instantValue(assessment, "assessedAt")
            || !assessment.path("findings").isArray()
            || !assessment.path("uncoveredRuleIds").isArray()) {
            return unknownAssessment(contract, "J5_ASSESSMENT_FIELDS_INVALID");
        }
        Integer critical = integerValue(assessment, "confirmedCriticalRuleCount");
        Integer covered = integerValue(assessment, "coveredConfirmedCriticalRuleCount");
        Integer executed = integerValue(assessment, "executedScenarioCount");
        Integer planned = integerValue(assessment, "plannedScenarioCount");
        if (critical == null || covered == null || executed == null || planned == null
            || critical < 0 || covered < 0 || executed < 0 || planned < 0
            || covered > critical || executed > planned) {
            return unknownAssessment(contract, "J5_ASSESSMENT_COUNTS_INVALID");
        }
        boolean confirmedBlocking = false;
        boolean hypothesisBlocking = false;
        boolean concern = false;
        for (JsonNode finding : assessment.path("findings")) {
            if (!enumValue(finding, "certainty", Set.of("CONFIRMED", "HYPOTHESIS"))
                || !enumValue(finding, "severity", Set.of(
                    "INFO", "LOW", "MEDIUM", "HIGH", "CRITICAL"))) {
                return unknownAssessment(contract, "J5_SECURITY_FINDING_INVALID");
            }
            String certainty = finding.path("certainty").asText();
            String severity = finding.path("severity").asText();
            boolean high = Set.of("HIGH", "CRITICAL").contains(severity);
            confirmedBlocking = confirmedBlocking || "CONFIRMED".equals(certainty) && high;
            hypothesisBlocking = hypothesisBlocking || "HYPOTHESIS".equals(certainty) && high;
            concern = concern || !high && !"INFO".equals(severity);
        }
        String status = assessment.path("status").asText();
        if ("NOT_EVALUATED".equals(status)) {
            return unknownAssessment(contract, "J5_SECURITY_NOT_EVALUATED");
        }
        if ("FAILED".equals(status)) {
            return confirmedBlocking
                ? assessed(contract, SignalState.FAIL, "J5_SECURITY_FAILURE_CONFIRMED", false)
                : unknownAssessment(contract, "J5_SECURITY_FAILURE_NOT_SUPPORTED");
        }
        boolean complete = critical > 0 && covered.equals(critical)
            && planned > 0 && executed.equals(planned)
            && assessment.path("uncoveredRuleIds").isEmpty();
        if (!complete || confirmedBlocking || hypothesisBlocking) {
            return unknownAssessment(contract, "J5_SECURITY_SUCCESS_CONTRADICTORY");
        }
        return concern
            ? assessed(contract, SignalState.WARN, "J5_SECURITY_LOW_RISK_CONCERN", false)
            : assessed(contract, SignalState.PASS, "J5_SECURITY_SCOPE_PASSED", false);
    }

    private ArtifactAssessment assessJ5Sandbox(
        ArtifactContract contract,
        JsonNode value,
        ReleaseScope scope
    ) {
        if (!exactValue(value, "j5-sandbox-receipt-v1", Set.of(
            "schemaVersion", "snapshot", "receipt"))) {
            return unknownAssessment(contract, "J5_SANDBOX_SHAPE_INVALID");
        }
        JsonNode snapshot = value.path("snapshot");
        JsonNode receipt = value.path("receipt");
        JsonNode plan = snapshot.path("plan");
        JsonNode sources = snapshot.path("sources");
        JsonNode code = sources.path("code");
        JsonNode binding = receipt.path("binding");
        JsonNode sast = receipt.path("sastReport");
        boolean revision = exactRevision(
            code.path("commitHash"), scope.sourceRevision());
        Set<String> planned = scenarioIds(plan.path("scenarios"));
        Set<String> executed = textSet(receipt.path("executedScenarioIds"));
        Set<String> resultIds = scenarioResultIds(receipt.path("scenarioResults"));
        Set<String> sourceFiles = fieldTextSet(code.path("files"), "contentHash");
        Set<String> scannedFiles = textSet(sast.path("analyzedFileHashes"));
        if (!matchesTenantProjectWorkspace(snapshot.path("scope"), scope)
            || !enumValue(snapshot, "stage", Set.of("EXECUTED"))
            || !shaValue(snapshot, "snapshotHash")
            || !plan.isObject() || !shaValue(plan, "planHash")
            || planned == null || planned.isEmpty()
            || !sources.isObject() || !shaValue(sources, "bundleHash")
            || !code.isObject() || !revisionValue(code, "commitHash")
            || !shaValue(code, "snapshotHash") || sourceFiles == null || sourceFiles.isEmpty()
            || !receipt.isObject() || !receipt.equals(snapshot.path("executionReceipt"))
            || !shaValue(receipt, "receiptHash") || !shaValue(receipt, "resultDigest")
            || !binding.isObject() || !shaValue(binding, "bindingHash")
            || !shaValue(binding, "sourceBundleHash") || !shaValue(binding, "planHash")
            || !shaValue(binding, "scenarioSetHash")
            || !sameText(binding.path("sourceBundleHash"), sources.path("bundleHash"))
            || !sameText(binding.path("planHash"), plan.path("planHash"))
            || !enumValue(receipt, "outcome", Set.of("COMPLETE", "PARTIAL", "FAILED"))
            || executed == null || resultIds == null
            || !enumValue(sast, "status", Set.of(
                "COMPLETE", "FAILED", "NOT_EVALUATED"))) {
            return assessed(contract, SignalState.UNKNOWN, "J5_SANDBOX_BINDING_INVALID", revision);
        }
        String outcome = receipt.path("outcome").asText();
        if ("FAILED".equals(outcome)) {
            return assessed(contract, SignalState.FAIL, "J5_SANDBOX_FAILURE_CONFIRMED", revision);
        }
        if (!"COMPLETE".equals(outcome)
            || !"COMPLETE".equals(receipt.path("sastReport").path("status").asText())
            || receipt.path("executedScenarioIds").isEmpty()
            || receipt.path("scenarioResults").isEmpty()) {
            return assessed(contract, SignalState.UNKNOWN, "J5_SANDBOX_INCOMPLETE", revision);
        }
        boolean failedScenario = false;
        Set<String> results = new HashSet<>();
        for (JsonNode result : receipt.path("scenarioResults")) {
            if (!nonBlankText(result, "scenarioId")
                || !enumValue(result, "status", Set.of("PASSED", "FAILED", "NOT_EVALUATED"))
                || "NOT_EVALUATED".equals(result.path("status").asText())
                || !results.add(result.path("scenarioId").asText())) {
                return assessed(contract, SignalState.UNKNOWN, "J5_SANDBOX_RESULTS_INVALID", revision);
            }
            failedScenario = failedScenario || "FAILED".equals(result.path("status").asText());
        }
        if (!planned.equals(executed) || !executed.equals(results)
            || !resultIds.equals(results) || !sourceFiles.equals(scannedFiles)) {
            return assessed(contract, SignalState.UNKNOWN, "J5_SANDBOX_RESULT_SET_MISMATCH", revision);
        }
        if (failedScenario) {
            return assessed(contract, SignalState.FAIL,
                "J5_SANDBOX_SCENARIO_FAILURE_CONFIRMED", revision);
        }
        return assessed(contract, SignalState.PASS, "J5_SANDBOX_EXECUTION_CONFIRMED", revision);
    }

    private ArtifactAssessment assessJ6Cleanup(
        ArtifactContract contract,
        JsonNode value,
        ReleaseScope scope,
        UUID sessionId,
        Instant asOf
    ) {
        if (!exactValue(value, "j6-cleanup-receipt-v1", Set.of(
            "schemaVersion", "issuedArtifact", "cleanup"))) {
            return unknownAssessment(contract, "J6_CLEANUP_SHAPE_INVALID");
        }
        return assessJ6CleanupValue(contract, value, scope, sessionId, asOf, false);
    }

    private ArtifactAssessment assessJ6Decision(
        ArtifactContract contract,
        JsonNode value,
        ReleaseScope scope,
        UUID sessionId,
        Instant asOf
    ) {
        if (!exactValue(value, "j6-lifecycle-decision-v1", Set.of(
            "schemaVersion", "cleanupArtifact", "decision"))) {
            return unknownAssessment(contract, "J6_DECISION_SHAPE_INVALID");
        }
        JsonNode cleanupArtifact = value.path("cleanupArtifact");
        JsonNode decision = value.path("decision");
        ArtifactAssessment cleanup = exactValue(cleanupArtifact, "j6-cleanup-receipt-v1", Set.of(
            "schemaVersion", "issuedArtifact", "cleanup"))
            ? assessJ6CleanupValue(contract, cleanupArtifact, scope, sessionId, asOf, false)
            : unknownAssessment(contract, "J6_DECISION_CLEANUP_INVALID");
        JsonNode envelope = decision.path("envelope");
        JsonNode cleanupEnvelope = cleanupArtifact.path("cleanup").path("envelope");
        Instant decisionCreatedAt = instant(envelope, "createdAt");
        Instant evaluatedAt = instant(decision, "evaluatedAt");
        Instant cleanupCreatedAt = instant(cleanupEnvelope, "createdAt");
        if (!matchesJ6Scope(envelope.path("scope"), scope, sessionId)
            || !enumValue(decision, "status", Set.of("SUCCEEDED", "BLOCKED", "UNKNOWN"))
            || !decision.path("reasons").isArray()
            || !enumValue(envelope, "kind", Set.of("DECISION"))
            || !enumValue(envelope, "state", Set.of("SUCCEEDED", "BLOCKED", "UNKNOWN"))
            || asOf == null || decisionCreatedAt == null || evaluatedAt == null
            || cleanupCreatedAt == null || !decisionCreatedAt.equals(evaluatedAt)
            || evaluatedAt.isBefore(cleanupCreatedAt) || evaluatedAt.isAfter(asOf)
            || !sameText(envelope.path("retentionExpiresAt"),
                cleanupEnvelope.path("retentionExpiresAt"))) {
            return unknownAssessment(contract, "J6_DECISION_FIELDS_INVALID");
        }
        boolean exactLatest = sameText(decision.path("latestDocumentId"),
            cleanupEnvelope.path("documentId"))
            && sameText(decision.path("latestDocumentHash"), cleanupEnvelope.path("lifecycleHash"))
            && sameText(envelope.path("previousHash"), decision.path("latestDocumentHash"));
        String status = decision.path("status").asText();
        if ("UNKNOWN".equals(status)) {
            return unknownAssessment(contract, "J6_DECISION_UNKNOWN");
        }
        if ("SUCCEEDED".equals(status)) {
            if (!"SUCCEEDED".equals(envelope.path("state").asText())
                || !decision.path("reasons").isEmpty() || !exactLatest
                || cleanup.conclusionState() != SignalState.PASS
                || !enumValue(envelope, "cleanupStatus", Set.of("DELETED"))) {
                return unknownAssessment(contract, "J6_DECISION_SUCCESS_CONTRADICTORY");
            }
            return assessed(contract, SignalState.PASS, "J6_LIFECYCLE_SUCCESS_CONFIRMED", false);
        }
        if (!"BLOCKED".equals(envelope.path("state").asText())
            || decision.path("reasons").isEmpty() || !exactLatest) {
            return unknownAssessment(contract, "J6_DECISION_BLOCKED_CONTRADICTORY");
        }
        return assessed(contract, SignalState.FAIL, "J6_LIFECYCLE_BLOCKED_CONFIRMED", false);
    }

    private ArtifactAssessment assessJ6CleanupValue(
        ArtifactContract contract,
        JsonNode value,
        ReleaseScope scope,
        UUID sessionId,
        Instant asOf,
        boolean revision
    ) {
        JsonNode cleanup = value.path("cleanup");
        JsonNode envelope = cleanup.path("envelope");
        JsonNode claim = cleanup.path("cleanup");
        JsonNode verification = cleanup.path("cleanupVerification");
        JsonNode issuedArtifact = value.path("issuedArtifact");
        JsonNode issued = issuedArtifact.path("issued");
        JsonNode issuedEnvelope = issued.path("envelope");
        JsonNode issuance = issued.path("issuance");
        JsonNode issuanceVerification = issued.path("issuanceVerification");
        if (!matchesJ6Scope(envelope.path("scope"), scope, sessionId)
            || !"j6-issuance-receipt-v1".equals(textValue(issuedArtifact, "schemaVersion"))
            || !matchesJ6Scope(issuedEnvelope.path("scope"), scope, sessionId)
            || !enumValue(issuedEnvelope, "kind", Set.of("ISSUANCE"))
            || !enumValue(issuedEnvelope, "state", Set.of("ISSUED"))
            || !shaValue(issuedEnvelope, "lifecycleHash")
            || !uuidValue(issued, "datasetId") || !uuidValue(envelope, "documentId")
            || !uuidValue(issuedEnvelope, "documentId")
            || !shaValue(issued, "manifestHash") || !shaValue(issued, "contentHash")
            || !shaValue(issued, "storageHandleHash")
            || !shaValue(envelope, "lifecycleHash")
            || !shaValue(envelope, "evidenceReceiptHash")
            || !shaValue(verification, "receiptHash")
            || !sameText(cleanup.path("datasetId"), issued.path("datasetId"))
            || !sameText(claim.path("datasetId"), issued.path("datasetId"))
            || !sameText(cleanup.path("issuanceDocumentId"), issuedEnvelope.path("documentId"))
            || !sameText(cleanup.path("issuanceHash"), issuedEnvelope.path("lifecycleHash"))
            || !sameText(cleanup.path("manifestHash"), issued.path("manifestHash"))
            || !sameText(cleanup.path("contentHash"), issued.path("contentHash"))
            || !sameText(cleanup.path("storageHandleHash"), issued.path("storageHandleHash"))
            || !sameText(claim.path("manifestHash"), issued.path("manifestHash"))
            || !sameText(claim.path("contentHash"), issued.path("contentHash"))
            || !sameText(claim.path("storageHandleHash"), issued.path("storageHandleHash"))
            || !enumValue(envelope, "kind", Set.of("CLEANUP"))
            || !enumValue(envelope, "state", Set.of(
                "CLEANED", "BLOCKED", "UNKNOWN"))
            || !enumValue(envelope, "privacyStatus", Set.of(
                "PASSED", "FAILED", "UNKNOWN", "NOT_EVALUATED"))
            || !enumValue(envelope, "constraintsStatus", Set.of(
                "PASSED", "FAILED", "UNKNOWN", "NOT_EVALUATED"))
            || !enumValue(envelope, "qualityStatus", Set.of(
                "PASSED", "FAILED", "UNKNOWN", "NOT_EVALUATED"))
            || !enumValue(envelope, "cleanupStatus", Set.of(
                "DELETED", "PARTIAL", "NOT_FOUND", "FAILED", "UNKNOWN", "NOT_APPLICABLE"))
            || !enumValue(claim, "status", Set.of(
                "DELETED", "PARTIAL", "NOT_FOUND", "FAILED", "UNKNOWN", "NOT_APPLICABLE"))
            || !enumValue(claim, "residualScanStatus", Set.of(
                "PASSED", "FAILED", "UNKNOWN", "NOT_EVALUATED"))
            || !enumValue(verification, "verdict", Set.of("VERIFIED", "REJECTED", "UNKNOWN"))
            || !enumValue(verification, "kind", Set.of("CLEANUP"))
            || !enumValue(issuance, "status", Set.of("PASSED"))
            || !enumValue(issuanceVerification, "verdict", Set.of("VERIFIED"))
            || !enumValue(issuanceVerification, "kind", Set.of("ISSUANCE"))
            || longValue(claim, "deletedObjectCount") == null
            || claim.path("deletedObjectCount").longValue() < 0
            || !validJ6Timeline(
                issuedEnvelope, issuance, issuanceVerification,
                envelope, claim, verification, asOf)) {
            return assessed(contract, SignalState.UNKNOWN, "J6_CLEANUP_FIELDS_INVALID", revision);
        }
        boolean unknown = Set.of("UNKNOWN", "NOT_EVALUATED").contains(
                claim.path("residualScanStatus").asText())
            || "UNKNOWN".equals(claim.path("status").asText())
            || "UNKNOWN".equals(verification.path("verdict").asText())
            || Set.of("UNKNOWN", "NOT_EVALUATED").contains(envelope.path("privacyStatus").asText())
            || Set.of("UNKNOWN", "NOT_EVALUATED").contains(envelope.path("constraintsStatus").asText())
            || Set.of("UNKNOWN", "NOT_EVALUATED").contains(envelope.path("qualityStatus").asText());
        if (unknown) {
            return assessed(contract, SignalState.UNKNOWN, "J6_CLEANUP_NOT_EVALUATED", revision);
        }
        boolean passed = "CLEANED".equals(envelope.path("state").asText())
            && "DELETED".equals(envelope.path("cleanupStatus").asText())
            && "PASSED".equals(envelope.path("privacyStatus").asText())
            && "PASSED".equals(envelope.path("constraintsStatus").asText())
            && "PASSED".equals(envelope.path("qualityStatus").asText())
            && "DELETED".equals(claim.path("status").asText())
            && "PASSED".equals(claim.path("residualScanStatus").asText())
            && claim.path("deletedObjectCount").longValue() > 0
            && "VERIFIED".equals(verification.path("verdict").asText())
            && sameText(envelope.path("evidenceReceiptHash"), verification.path("receiptHash"));
        if (passed) {
            return assessed(contract, SignalState.PASS,
                "J6_CLEANUP_DELETED_WITHOUT_RESIDUE", revision);
        }
        boolean contradictorySuccess = "CLEANED".equals(envelope.path("state").asText())
            || "DELETED".equals(envelope.path("cleanupStatus").asText())
            || "DELETED".equals(claim.path("status").asText());
        return contradictorySuccess
            ? assessed(contract, SignalState.UNKNOWN, "J6_CLEANUP_CONCLUSION_CONTRADICTORY", revision)
            : assessed(contract, SignalState.FAIL, "J6_CLEANUP_FAILURE_CONFIRMED", revision);
    }

    private ArtifactAssessment assessed(
        ArtifactContract contract,
        SignalState state,
        String reason,
        boolean revisionBound
    ) {
        return assessed(contract, state, reason,
            revisionBound ? RevisionBinding.DIRECT : RevisionBinding.NONE);
    }

    private ArtifactAssessment assessed(
        ArtifactContract contract,
        SignalState state,
        String reason,
        RevisionBinding revisionBinding
    ) {
        return new ArtifactAssessment(
            state,
            contract.kind().name() + ":" + Objects.requireNonNull(reason, "reason"),
            revisionBinding);
    }

    private ArtifactAssessment unknownAssessment(ArtifactContract contract, String reason) {
        return assessed(contract, SignalState.UNKNOWN,
            contract.unknownConclusionCode() + ":" + reason, false);
    }

    private boolean exactValue(JsonNode value, String schemaVersion, Set<String> expectedFields) {
        return value != null && value.isObject() && fields(value).equals(expectedFields)
            && schemaVersion.equals(textValue(value, "schemaVersion"));
    }

    private String textValue(JsonNode object, String field) {
        if (object == null || !object.isObject() || !object.path(field).isTextual()) {
            return null;
        }
        return object.path(field).asText();
    }

    private boolean nonBlankText(JsonNode object, String field) {
        String value = textValue(object, field);
        return value != null && !value.isBlank() && value.indexOf('\0') < 0;
    }

    private boolean safeArtifactRef(String value) {
        String prefix = "artifact://sanitized/";
        if (value == null || !value.startsWith(prefix)) return false;
        String path = value.substring(prefix.length());
        return !path.isBlank()
            && !path.contains("..")
            && !path.contains("//")
            && !path.contains("@")
            && !path.contains("\\")
            && path.matches("[A-Za-z0-9][A-Za-z0-9._/-]*");
    }

    private boolean enumValue(JsonNode object, String field, Set<String> allowed) {
        String value = textValue(object, field);
        return value != null && allowed.contains(value);
    }

    private boolean uuidValue(JsonNode object, String field) {
        return isUuid(object == null ? null : object.path(field));
    }

    private UUID uuid(JsonNode object, String field) {
        String value = textValue(object, field);
        if (value == null) return null;
        try {
            UUID parsed = UUID.fromString(value);
            return parsed.getMostSignificantBits() == 0L && parsed.getLeastSignificantBits() == 0L
                ? null : parsed;
        } catch (RuntimeException error) {
            return null;
        }
    }

    private boolean sameUuid(UUID expected, JsonNode object, String field) {
        return Objects.equals(expected, uuid(object, field));
    }

    private boolean isUuid(JsonNode node) {
        if (node == null || !node.isTextual()) return false;
        try {
            UUID value = UUID.fromString(node.asText());
            return value.getMostSignificantBits() != 0L || value.getLeastSignificantBits() != 0L;
        } catch (RuntimeException error) {
            return false;
        }
    }

    private boolean shaValue(JsonNode object, String field) {
        String value = textValue(object, field);
        return value != null && value.matches("[0-9a-f]{64}");
    }

    private boolean proofShaValue(JsonNode object, String field) {
        return shaValue(object, field)
            && !ZERO_SHA256.equals(object.path(field).asText())
            && !EMPTY_SHA256.equals(object.path(field).asText());
    }

    private boolean instantValue(JsonNode object, String field) {
        String value = textValue(object, field);
        if (value == null) return false;
        try {
            Instant.parse(value);
            return true;
        } catch (RuntimeException error) {
            return false;
        }
    }

    private Instant instant(JsonNode object, String field) {
        String value = textValue(object, field);
        if (value == null) return null;
        try {
            return Instant.parse(value);
        } catch (RuntimeException error) {
            return null;
        }
    }

    private boolean sameDatabaseInstant(Instant stored, Instant encoded) {
        return stored != null && encoded != null
            && Math.abs(Duration.between(stored, encoded).toNanos()) < 1_000;
    }

    private Integer integerValue(JsonNode object, String field) {
        if (object == null || !object.isObject() || !object.path(field).isIntegralNumber()
            || !object.path(field).canConvertToInt()) {
            return null;
        }
        return object.path(field).intValue();
    }

    private Long longValue(JsonNode object, String field) {
        if (object == null || !object.isObject() || !object.path(field).isIntegralNumber()
            || !object.path(field).canConvertToLong()) {
            return null;
        }
        return object.path(field).longValue();
    }

    private Integer measuredBasisPoints(JsonNode metric) {
        if (metric == null || !metric.isObject()
            || !fields(metric).equals(Set.of("evaluated", "basisPoints"))
            || !metric.path("evaluated").isBoolean() || !metric.path("evaluated").booleanValue()) {
            return null;
        }
        return integerValue(metric, "basisPoints");
    }

    private boolean basisPoints(int value) {
        return value >= 0 && value <= 10_000;
    }

    private boolean sameText(JsonNode left, JsonNode right) {
        return left != null && right != null && left.isTextual() && right.isTextual()
            && left.asText().equals(right.asText());
    }

    private boolean exactRevision(JsonNode node, String expected) {
        return node != null && node.isTextual()
            && expected.equalsIgnoreCase(node.asText().trim());
    }

    private boolean matchesTenantProjectWorkspace(JsonNode value, ReleaseScope expected) {
        return value != null && value.isObject()
            && expected.tenantId().equals(textValue(value, "tenantId"))
            && expected.projectId().toString().equals(textValue(value, "projectId"))
            && expected.workspaceId().toString().equals(textValue(value, "workspaceId"));
    }

    private boolean matchesWorkspaceTaskScope(JsonNode value, ReleaseScope expected) {
        return value != null && value.isObject()
            && expected.workspaceId().toString().equals(textValue(value, "workspaceId"))
            && expected.taskBoardId().toString().equals(textValue(value, "taskBoardId"))
            && expected.taskId().toString().equals(textValue(value, "taskId"));
    }

    private boolean matchesJ6Scope(
        JsonNode value,
        ReleaseScope expected,
        UUID sessionId
    ) {
        return matchesTenantProjectWorkspace(value, expected)
            && expected.taskBoardId().toString().equals(textValue(value, "taskBoardId"))
            && expected.taskId().toString().equals(textValue(value, "taskId"))
            && sessionId != null
            && sessionId.toString().equals(textValue(value, "sessionId"));
    }

    private boolean validJ6Timeline(
        JsonNode issuedEnvelope,
        JsonNode issuance,
        JsonNode issuanceVerification,
        JsonNode cleanupEnvelope,
        JsonNode cleanupClaim,
        JsonNode cleanupVerification,
        Instant asOf
    ) {
        if (asOf == null) return false;
        Instant issuedAt = instant(issuance, "issuedAt");
        Instant issuanceExpiresAt = instant(issuance, "expiresAt");
        Instant issuedCreatedAt = instant(issuedEnvelope, "createdAt");
        Instant issuanceVerifiedAt = instant(issuanceVerification, "verifiedAt");
        Instant issuanceVerificationExpiresAt = instant(issuanceVerification, "expiresAt");
        Instant cleanedAt = instant(cleanupClaim, "cleanedAt");
        Instant cleanupCreatedAt = instant(cleanupEnvelope, "createdAt");
        Instant retentionExpiresAt = instant(cleanupEnvelope, "retentionExpiresAt");
        Instant issuedRetentionExpiresAt = instant(issuedEnvelope, "retentionExpiresAt");
        Instant cleanupVerifiedAt = instant(cleanupVerification, "verifiedAt");
        Instant cleanupVerificationExpiresAt = instant(cleanupVerification, "expiresAt");
        if (issuedAt == null || issuanceExpiresAt == null || issuedCreatedAt == null
            || issuanceVerifiedAt == null || issuanceVerificationExpiresAt == null
            || cleanedAt == null || cleanupCreatedAt == null || retentionExpiresAt == null
            || issuedRetentionExpiresAt == null || cleanupVerifiedAt == null
            || cleanupVerificationExpiresAt == null) {
            return false;
        }
        return issuedCreatedAt.equals(issuedAt)
            && issuedAt.isBefore(issuanceExpiresAt)
            && !issuanceExpiresAt.isAfter(retentionExpiresAt)
            && issuanceVerifiedAt.compareTo(issuedAt) >= 0
            && issuanceVerifiedAt.isBefore(issuanceVerificationExpiresAt)
            && cleanupCreatedAt.equals(cleanedAt)
            && cleanedAt.compareTo(issuedAt) >= 0
            && !cleanedAt.isAfter(retentionExpiresAt)
            && cleanupVerifiedAt.compareTo(cleanedAt) >= 0
            && cleanupVerifiedAt.isBefore(cleanupVerificationExpiresAt)
            && retentionExpiresAt.equals(issuedRetentionExpiresAt)
            && !issuedAt.isAfter(asOf) && !issuanceVerifiedAt.isAfter(asOf)
            && !cleanedAt.isAfter(asOf) && !cleanupVerifiedAt.isAfter(asOf)
            && !cleanupCreatedAt.isAfter(asOf);
    }

    private boolean revisionValue(JsonNode object, String field) {
        String value = textValue(object, field);
        return value != null && value.matches("(?:[0-9a-fA-F]{40}|[0-9a-fA-F]{64})");
    }

    private Set<String> textSet(JsonNode array) {
        if (array == null || !array.isArray()) return null;
        Set<String> result = new HashSet<>();
        for (JsonNode value : array) {
            if (!value.isTextual() || value.asText().isBlank() || !result.add(value.asText())) {
                return null;
            }
        }
        return result;
    }

    private JsonNode parse(String json) {
        try {
            return mapper.readTree(json);
        } catch (Exception error) {
            throw new SecurityException("J7_RELEASE_LEDGER_JSON_INVALID", error);
        }
    }

    private Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        node.fieldNames().forEachRemaining(result::add);
        return result;
    }

    private String expectedRoute(JourneySource source) {
        return switch (source) {
            case J1_REQUIREMENTS -> "J1_REQUIREMENTS_TO_TESTS";
            case J2_REGRESSION -> "J2_IMPACT_REGRESSION";
            case J3_DEFECT_RETEST -> "J3_FAILURE_TRIAGE";
            case J4_EXPLORATORY_UI -> "J4_EXPLORATORY_UI";
            case J5_SECURITY -> "J5_SECURITY_REVIEW";
            case J6_TEST_DATA -> "J6_TEST_DATA";
        };
    }

    private static Map<JourneySource, SourceContract> sourceContracts() {
        Map<JourneySource, SourceContract> result = new EnumMap<>(JourneySource.class);
        result.put(JourneySource.J1_REQUIREMENTS, new SourceContract(
            new ArtifactContract(
                "j1.coverage-matrix", EvidenceKind.J1_REQUIREMENT_COVERAGE,
                QualityDimension.COVERAGE, false,
                "j7.j1.coverage.present", "j7.j1.coverage.revision",
                "j7.j1.coverage.conclusion", "J7_J1_COVERAGE_CONCLUSION_NOT_PROVEN",
                SignalSeverity.HIGH),
            new ArtifactContract(
                "j1.tms-publish-receipt", EvidenceKind.J1_TMS_PUBLICATION,
                QualityDimension.REQUIREMENTS, true,
                "j7.j1.publication.present", "j7.j1.publication.revision",
                "j7.j1.publication.conclusion", "J7_J1_PUBLICATION_CONCLUSION_NOT_PROVEN",
                SignalSeverity.HIGH)));
        result.put(JourneySource.J2_REGRESSION, new SourceContract(
            new ArtifactContract(
                "j2.regression-plan", EvidenceKind.J2_REGRESSION_ASSESSMENT,
                QualityDimension.REGRESSION, false,
                "j7.j2.regression.present", "j7.j2.regression.revision",
                "j7.j2.regression.conclusion", "J7_J2_REGRESSION_CONCLUSION_NOT_PROVEN",
                SignalSeverity.HIGH),
            new ArtifactContract(
                "j2.ci-run-receipt", EvidenceKind.J2_CI_RECEIPT,
                QualityDimension.PERFORMANCE, true,
                "j7.j2.ci.present", "j7.j2.ci.revision",
                "j7.j2.ci.conclusion", "J7_J2_CI_CONCLUSION_NOT_PROVEN",
                SignalSeverity.HIGH)));
        result.put(JourneySource.J3_DEFECT_RETEST, new SourceContract(
            new ArtifactContract(
                "j3.root-cause", EvidenceKind.J3_FAILURE_TRIAGE,
                QualityDimension.DEFECTS, false,
                "j7.j3.triage.present", "j7.j3.triage.revision",
                "j7.j3.triage.conclusion", "J7_J3_TRIAGE_CONCLUSION_NOT_PROVEN",
                SignalSeverity.HIGH),
            new ArtifactContract(
                "j3.retest-receipt", EvidenceKind.J3_DEFECT_RETEST_STATUS,
                QualityDimension.DEFECTS, true,
                "j7.j3.retest.present", "j7.j3.retest.revision",
                "j7.j3.retest.conclusion", "J7_J3_RETEST_CONCLUSION_NOT_PROVEN",
                SignalSeverity.HIGH)));
        result.put(JourneySource.J4_EXPLORATORY_UI, new SourceContract(
            new ArtifactContract(
                "j4.browser-artifacts", EvidenceKind.J4_EXPLORATORY_RUN,
                QualityDimension.EXPLORATORY, true,
                "j7.j4.browser.present", "j7.j4.browser.revision",
                "j7.j4.browser.conclusion", "J7_J4_BROWSER_CONCLUSION_NOT_PROVEN",
                SignalSeverity.MEDIUM),
            new ArtifactContract(
                "j4.findings", EvidenceKind.J4_HUMAN_FINDING_REVIEW,
                QualityDimension.EXPLORATORY, false,
                "j7.j4.review.present", "j7.j4.review.revision",
                "j7.j4.review.conclusion", "J7_J4_FINDING_CONCLUSION_NOT_PROVEN",
                SignalSeverity.HIGH)));
        result.put(JourneySource.J5_SECURITY, new SourceContract(
            new ArtifactContract(
                "j5.security-findings", EvidenceKind.J5_SECURITY_ASSESSMENT,
                QualityDimension.SECURITY, false,
                "j7.j5.assessment.present", "j7.j5.assessment.revision",
                "j7.j5.assessment.conclusion", "J7_J5_SECURITY_CONCLUSION_NOT_PROVEN",
                SignalSeverity.CRITICAL),
            new ArtifactContract(
                "j5.security-sandbox-receipt", EvidenceKind.J5_SANDBOX_RECEIPT,
                QualityDimension.SECURITY, true,
                "j7.j5.sandbox.present", "j7.j5.sandbox.revision",
                "j7.j5.sandbox.conclusion", "J7_J5_SANDBOX_CONCLUSION_NOT_PROVEN",
                SignalSeverity.CRITICAL)));
        result.put(JourneySource.J6_TEST_DATA, new SourceContract(
            new ArtifactContract(
                "j6.lifecycle-decision", EvidenceKind.J6_PRIVACY_VALIDATION,
                QualityDimension.PRIVACY, false,
                "j7.j6.privacy.present", "j7.j6.privacy.revision",
                "j7.j6.privacy.conclusion", "J7_J6_PRIVACY_CONCLUSION_NOT_PROVEN",
                SignalSeverity.CRITICAL),
            new ArtifactContract(
                "j6.cleanup-receipt", EvidenceKind.J6_RETENTION_CLEANUP,
                QualityDimension.PRIVACY, true,
                "j7.j6.cleanup.present", "j7.j6.cleanup.revision",
                "j7.j6.cleanup.conclusion", "J7_J6_CLEANUP_CONCLUSION_NOT_PROVEN",
                SignalSeverity.CRITICAL)));
        return Map.copyOf(result);
    }

    private UUID stableUuid(Object... values) {
        StringBuilder canonical = new StringBuilder("j7-stable-id-v1\n");
        for (Object value : values) canonical.append(value).append('\0');
        return UUID.nameUUIDFromBytes(canonical.toString().getBytes(StandardCharsets.UTF_8));
    }

    static String sourceWatermark(
        UUID selectionId,
        String selectionHash,
        UUID sourceRunId,
        String runReceiptSetHash
    ) {
        UUID exactSelectionId = Objects.requireNonNull(selectionId, "selectionId");
        UUID exactSourceRunId = Objects.requireNonNull(sourceRunId, "sourceRunId");
        String exactSelectionHash = hash(selectionHash, "selectionHash");
        String exactReceiptSetHash = hash(runReceiptSetHash, "runReceiptSetHash");
        String bindingHash = sha256(String.join("\0",
            "j7-source-watermark-v2",
            exactSelectionId.toString(),
            exactSelectionHash,
            exactSourceRunId.toString(),
            exactReceiptSetHash));
        return "j7-v2:selection:" + exactSelectionId
            + ":workspace-run:" + exactSourceRunId
            + ":binding:" + bindingHash;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static String hash(String value, String field) {
        String result = text(value, field).toLowerCase(java.util.Locale.ROOT);
        if (!result.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " is not SHA-256");
        }
        return result;
    }

    private static String text(String value, String field) {
        String result = Objects.requireNonNull(value, field).trim();
        if (result.isEmpty()) throw new IllegalArgumentException(field + " is empty");
        return result;
    }

    private static <T> T required(T value, String field) {
        return Objects.requireNonNull(value, field);
    }

    public record RegistrationCommand(
        UUID selectionId,
        UUID workspaceId,
        UUID releaseRunId,
        UUID releaseStepId,
        String tenantId,
        UUID projectId,
        UUID sessionId,
        String releaseId,
        String releaseVersion,
        String candidateId,
        String environment,
        String sourceRevision,
        Instant asOf,
        UUID candidateArtifactId,
        String candidateArtifactHash,
        UUID evidenceArtifactId,
        String evidenceArtifactHash,
        Map<JourneySource, UUID> sourceRunIds
    ) {
        public RegistrationCommand {
            Objects.requireNonNull(selectionId, "selectionId");
            Objects.requireNonNull(workspaceId, "workspaceId");
            Objects.requireNonNull(releaseRunId, "releaseRunId");
            Objects.requireNonNull(releaseStepId, "releaseStepId");
            tenantId = text(tenantId, "tenantId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(sessionId, "sessionId");
            releaseId = text(releaseId, "releaseId");
            releaseVersion = text(releaseVersion, "releaseVersion");
            candidateId = text(candidateId, "candidateId");
            environment = text(environment, "environment");
            sourceRevision = text(sourceRevision, "sourceRevision").toLowerCase(java.util.Locale.ROOT);
            if (!sourceRevision.matches("(?:[0-9a-f]{40}|[0-9a-f]{64})")) {
                throw new IllegalArgumentException("sourceRevision is not exact");
            }
            Objects.requireNonNull(asOf, "asOf");
            Objects.requireNonNull(candidateArtifactId, "candidateArtifactId");
            candidateArtifactHash = hash(candidateArtifactHash, "candidateArtifactHash");
            Objects.requireNonNull(evidenceArtifactId, "evidenceArtifactId");
            evidenceArtifactHash = hash(evidenceArtifactHash, "evidenceArtifactHash");
            Map<JourneySource, UUID> runs = new EnumMap<>(JourneySource.class);
            if (sourceRunIds != null) runs.putAll(sourceRunIds);
            if (!runs.keySet().equals(Set.of(JourneySource.values()))
                || runs.values().stream().anyMatch(Objects::isNull)
                || new HashSet<>(runs.values()).size() != JourneySource.values().length) {
                throw new IllegalArgumentException("all six unique J1-J6 runs are required");
            }
            sourceRunIds = Map.copyOf(runs);
        }
    }

    public record RegisteredSelection(
        UUID selectionId,
        ReleaseScope scope,
        UUID sessionId,
        Instant asOf,
        String selectionHash,
        UUID candidateArtifactId,
        String candidateArtifactHash,
        UUID evidenceArtifactId,
        String evidenceArtifactHash,
        Map<JourneySource, UUID> sourceRunIds,
        boolean createdNew
    ) {
        public RegisteredSelection {
            Objects.requireNonNull(selectionId, "selectionId");
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(asOf, "asOf");
            selectionHash = hash(selectionHash, "selectionHash");
            Objects.requireNonNull(candidateArtifactId, "candidateArtifactId");
            candidateArtifactHash = hash(candidateArtifactHash, "candidateArtifactHash");
            Objects.requireNonNull(evidenceArtifactId, "evidenceArtifactId");
            evidenceArtifactHash = hash(evidenceArtifactHash, "evidenceArtifactHash");
            sourceRunIds = Map.copyOf(sourceRunIds);
        }
    }

    private record SourceContract(ArtifactContract first, ArtifactContract second) {
        ArtifactContract byType(String artifactType) {
            if (first.artifactType().equals(artifactType)) return first;
            if (second.artifactType().equals(artifactType)) return second;
            throw new SecurityException("J7_RELEASE_ARTIFACT_TYPE_UNEXPECTED");
        }

        ArtifactContract find(String artifactType) {
            if (first.artifactType().equals(artifactType)) return first;
            if (second.artifactType().equals(artifactType)) return second;
            return null;
        }
    }

    private record ArtifactContract(
        String artifactType,
        EvidenceKind kind,
        QualityDimension dimension,
        boolean operationReceipt,
        String operationSignalId,
        String revisionSignalId,
        String conclusionSignalId,
        String unknownConclusionCode,
        SignalSeverity conclusionSeverity
    ) {
        String operationFactKey() {
            return "J7_" + kind.name() + "_IMMUTABLE_ARTIFACT_VERIFIED";
        }

        String conclusionFactKey() {
            return "J7_" + kind.name() + "_CONCLUSION";
        }
    }

    private enum RevisionBinding {
        NONE("J7_SOURCE_REVISION_NOT_PROVEN"),
        DIRECT("J7_EXACT_SOURCE_REVISION_PROVEN"),
        DERIVED("J7_SOURCE_REVISION_PROVEN_BY_EXACT_ARTIFACT_CHAIN"),
        SELECTION_CAPTURE("J7_RELEASE_SELECTION_SOURCE_REVISION_ASSOCIATED");

        private final String factKey;

        RevisionBinding(String factKey) {
            this.factKey = factKey;
        }
    }

    record ArtifactAssessment(
        SignalState conclusionState,
        String reasonCode,
        RevisionBinding revisionBinding
    ) {
        ArtifactAssessment {
            Objects.requireNonNull(conclusionState, "conclusionState");
            reasonCode = text(reasonCode, "reasonCode");
            Objects.requireNonNull(revisionBinding, "revisionBinding");
        }

        boolean revisionBound() {
            return revisionBinding != RevisionBinding.NONE;
        }
    }

    private record LedgerArtifact(
        UUID selectionId,
        String selectionHash,
        UUID selectionWorkspaceId,
        UUID selectionBoardId,
        UUID selectionTaskId,
        String selectionTenantId,
        UUID selectionProjectId,
        UUID selectionSessionId,
        UUID captureId,
        String boundSelectionHash,
        UUID sourceRunId,
        String boundRouteJourney,
        String boundSourceRevision,
        String runReceiptSetHash,
        String currentRunReceiptSetHash,
        UUID sourceRunBoardId,
        String sourceRunRouteJourney,
        String sourceRunExecutionKind,
        String sourceRunTenantId,
        UUID sourceRunProjectId,
        UUID sourceRunSessionId,
        Instant sourceRunStartedAt,
        UUID artifactId,
        String artifactType,
        String contentHash,
        long contentSize,
        String payloadJson,
        Instant createdAt,
        UUID artifactWorkspaceId,
        UUID artifactBoardId,
        UUID artifactRunId,
        UUID artifactStepId,
        UUID artifactTaskId,
        String artifactTenantId,
        UUID artifactProjectId,
        UUID artifactSessionId,
        UUID sourceStepId,
        String stepKey,
        UUID sourceTaskId,
        String stepCapabilityId,
        String stepCapabilityVersion,
        String stepInputPayloadJson,
        String stepInputHash,
        UUID sourceTaskBoardId,
        String sourceTaskStatus,
        Long sourceTaskClaimVersion,
        UUID receiptId,
        String receiptDigest,
        String receiptJson,
        String artifactsJson,
        UUID receiptRunId,
        UUID receiptStepId,
        UUID receiptTaskId,
        UUID receiptBoardId,
        String receiptWorkerId,
        Long receiptFencingToken,
        String receiptCapabilityId,
        String receiptCapabilityVersion,
        String receiptInputHash,
        String receiptOutputHash,
        String receiptOutcome,
        int receiptExitCode,
        String verifierId,
        String verificationEvidenceHash,
        Instant verifiedAt
    ) {
    }
}
