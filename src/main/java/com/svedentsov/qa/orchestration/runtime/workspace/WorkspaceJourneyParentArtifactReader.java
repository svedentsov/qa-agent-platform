package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionSnapshotHasher;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactReference;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactSet;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Resolves parent artifacts only from successful verified durable receipts. */
@Component
final class WorkspaceJourneyParentArtifactReader {

    private static final Set<String> ARTIFACT_FIELDS = Set.of(
            "artifactId", "artifactType", "contentHash", "size", "verificationId");
    private static final Set<String> RECEIPT_FIELDS = Set.of(
            "schemaVersion", "receiptId", "workspaceId", "boardId", "runId",
            "stepId", "taskId", "tenantId", "projectId", "sessionId", "workerId",
            "fencingToken", "capabilityId", "capabilityVersion", "inputHash",
            "outputHash", "outcome", "exitCode", "artifacts", "verifierId",
            "verificationEvidenceHash", "verifiedAt");

    private final DatabaseClient databaseClient;
    private final WorkspaceExecutionArtifactStore artifactStore;
    private final ObjectMapper objectMapper;

    WorkspaceJourneyParentArtifactReader(
            DatabaseClient databaseClient,
            WorkspaceExecutionArtifactStore artifactStore,
            ObjectMapper objectMapper
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.artifactStore = Objects.requireNonNull(artifactStore, "artifactStore");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper")
                .copy().findAndRegisterModules()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature());
    }

    Mono<Command> attach(Command command) {
        Command value = Objects.requireNonNull(command, "command");
        return parentReceipts(value)
                .concatMap(receipt -> references(value, receipt))
                .collectList()
                .map(references -> copy(value, ParentArtifactSet.exact(references)));
    }

    private Flux<ParentReceipt> parentReceipts(Command command) {
        return databaseClient.sql("""
                SELECT dependency.depends_on_step_id AS parent_step_id,
                       parent.queue_task_id AS parent_task_id,
                       receipt.receipt_id, receipt.board_id, receipt.worker_id,
                       receipt.fencing_token, receipt.capability_id,
                       receipt.capability_version, receipt.input_hash,
                       receipt.output_hash, receipt.outcome, receipt.exit_code,
                       receipt.artifacts_json, receipt.verifier_id,
                       receipt.verification_evidence_hash, receipt.verified_at,
                       receipt.receipt_digest, receipt.receipt_json
                FROM agent_task_workspace_run_step_dependencies dependency
                JOIN agent_task_workspace_run_steps parent
                  ON parent.run_id = dependency.run_id
                 AND parent.id = dependency.depends_on_step_id
                LEFT JOIN agent_task_workspace_step_receipts receipt
                  ON receipt.run_id = dependency.run_id
                 AND receipt.step_id = dependency.depends_on_step_id
                WHERE dependency.run_id = :runId
                  AND dependency.step_id = :stepId
                ORDER BY parent.step_key
                """)
                .bind("runId", command.runId())
                .bind("stepId", command.stepId())
                .map((row, metadata) -> new ParentReceipt(
                        row.get("parent_step_id", UUID.class),
                        row.get("parent_task_id", UUID.class),
                        row.get("receipt_id", UUID.class),
                        row.get("board_id", UUID.class),
                        row.get("worker_id", String.class),
                        row.get("fencing_token", Long.class),
                        row.get("capability_id", String.class),
                        row.get("capability_version", String.class),
                        row.get("input_hash", String.class),
                        row.get("output_hash", String.class),
                        row.get("outcome", String.class),
                        row.get("exit_code", Integer.class),
                        row.get("artifacts_json", String.class),
                        row.get("verifier_id", String.class),
                        row.get("verification_evidence_hash", String.class),
                        row.get("verified_at", Instant.class),
                        row.get("receipt_digest", String.class),
                        row.get("receipt_json", String.class)))
                .all()
                .map(receipt -> requireVerifiedReceipt(command, receipt));
    }

    private ParentReceipt requireVerifiedReceipt(Command command, ParentReceipt receipt) {
        if (receipt.parentStepId() == null || receipt.parentTaskId() == null) {
            throw unavailable("WORKSPACE_JOURNEY_PARENT_DEPENDENCY_INVALID");
        }
        if (receipt.receiptId() == null) {
            throw unavailable("WORKSPACE_JOURNEY_PARENT_RECEIPT_MISSING");
        }
        if (receipt.boardId() == null
                || receipt.workerId() == null || receipt.fencingToken() == null
                || receipt.capabilityId() == null || receipt.capabilityVersion() == null
                || receipt.inputHash() == null || receipt.outputHash() == null
                || receipt.exitCode() == null || receipt.artifactsJson() == null
                || receipt.receiptVerifierId() == null
                || receipt.verificationEvidenceHash() == null || receipt.verifiedAt() == null
                || receipt.receiptDigest() == null || receipt.receiptJson() == null
                || !"SUCCEEDED".equals(receipt.outcome())
                || receipt.exitCode() != 0
                || !receipt.receiptDigest().equals(
                        WorkspaceExecutionSnapshotHasher.sha256(receipt.receiptJson()))) {
            throw unavailable("WORKSPACE_JOURNEY_PARENT_RECEIPT_INVALID");
        }
        verifyReceiptJson(command, receipt);
        return receipt;
    }

    private void verifyReceiptJson(Command command, ParentReceipt receipt) {
        try {
            JsonNode payload = objectMapper.readTree(receipt.receiptJson());
            JsonNode artifacts = objectMapper.readTree(receipt.artifactsJson());
            if (payload == null || !payload.isObject() || !fields(payload).equals(RECEIPT_FIELDS)
                    || !"1.0".equals(text(payload, "schemaVersion"))
                    || !receipt.receiptId().equals(uuid(payload, "receiptId"))
                    || !command.workspaceId().equals(uuid(payload, "workspaceId"))
                    || !receipt.boardId().equals(uuid(payload, "boardId"))
                    || !command.runId().equals(uuid(payload, "runId"))
                    || !receipt.parentStepId().equals(uuid(payload, "stepId"))
                    || !receipt.parentTaskId().equals(uuid(payload, "taskId"))
                    || !command.scope().tenantId().equals(text(payload, "tenantId"))
                    || !command.scope().projectId().equals(uuid(payload, "projectId"))
                    || !command.scope().sessionId().equals(uuid(payload, "sessionId"))
                    || !receipt.workerId().equals(text(payload, "workerId"))
                    || !number(payload, "fencingToken").equals(receipt.fencingToken())
                    || !receipt.capabilityId().equals(text(payload, "capabilityId"))
                    || !receipt.capabilityVersion().equals(text(payload, "capabilityVersion"))
                    || !receipt.inputHash().equals(text(payload, "inputHash"))
                    || !receipt.outputHash().equals(text(payload, "outputHash"))
                    || !receipt.outcome().equals(text(payload, "outcome"))
                    || number(payload, "exitCode").intValue() != receipt.exitCode()
                    || artifacts == null || !artifacts.equals(payload.path("artifacts"))
                    || !receipt.receiptVerifierId().equals(text(payload, "verifierId"))
                    || !receipt.verificationEvidenceHash().equals(
                    text(payload, "verificationEvidenceHash"))
                    || !sameDatabaseInstant(receipt.verifiedAt(),
                    Instant.parse(text(payload, "verifiedAt")))) {
                throw unavailable("WORKSPACE_JOURNEY_PARENT_RECEIPT_PROVENANCE_INVALID");
            }
        } catch (WorkspaceJourneyCapabilityUnavailableException error) {
            throw error;
        } catch (Exception error) {
            WorkspaceJourneyCapabilityUnavailableException rejected = unavailable(
                    "WORKSPACE_JOURNEY_PARENT_RECEIPT_PROVENANCE_INVALID");
            rejected.initCause(error);
            throw rejected;
        }
    }

    private Flux<ParentArtifactReference> references(Command command, ParentReceipt receipt) {
        List<ArtifactClaim> claims = claims(receipt.artifactsJson());
        if (claims.isEmpty()) {
            return Flux.error(unavailable("WORKSPACE_JOURNEY_PARENT_ARTIFACTS_MISSING"));
        }
        return Flux.fromIterable(claims)
                .concatMap(claim -> artifactStore.find(claim.artifactId())
                        .switchIfEmpty(Mono.error(unavailable(
                                "WORKSPACE_JOURNEY_PARENT_ARTIFACT_MISSING")))
                        .map(stored -> {
                            if (!stored.artifactId().equals(claim.artifactId())
                                    || !stored.workspaceId().equals(command.workspaceId())
                                    || !stored.boardId().equals(receipt.boardId())
                                    || !stored.runId().equals(command.runId())
                                    || !stored.stepId().equals(receipt.parentStepId())
                                    || !stored.taskId().equals(receipt.parentTaskId())
                                    || !stored.tenantId().equals(command.scope().tenantId())
                                    || !stored.projectId().equals(command.scope().projectId())
                                    || !stored.sessionId().equals(command.scope().sessionId())
                                    || !stored.artifactType().equals(claim.artifactType())
                                    || !stored.contentHash().equals(claim.contentHash())
                                    || stored.contentSize() != claim.size()
                                    || stored.createdAt().isAfter(receipt.verifiedAt())) {
                                throw unavailable("WORKSPACE_JOURNEY_PARENT_ARTIFACT_PROVENANCE_INVALID");
                            }
                            return new ParentArtifactReference(
                                    stored.artifactId(), stored.artifactType(),
                                    stored.contentHash(), stored.contentSize(),
                                    receipt.parentStepId(), receipt.parentTaskId(),
                                    receipt.receiptId(), receipt.receiptDigest(),
                                    receipt.receiptVerifierId(), claim.verificationId(),
                                    receipt.verificationEvidenceHash(),
                                    receipt.verifiedAt());
                        }));
    }

    private List<ArtifactClaim> claims(String json) {
        try {
            JsonNode array = objectMapper.readTree(json);
            if (array == null || !array.isArray() || array.size() > 256) {
                throw unavailable("WORKSPACE_JOURNEY_PARENT_ARTIFACT_CLAIMS_INVALID");
            }
            List<ArtifactClaim> result = new ArrayList<>();
            for (JsonNode item : array) {
                if (!item.isObject() || !fields(item).equals(ARTIFACT_FIELDS)
                        || !item.path("size").canConvertToLong()) {
                    throw unavailable("WORKSPACE_JOURNEY_PARENT_ARTIFACT_CLAIMS_INVALID");
                }
                result.add(new ArtifactClaim(
                        UUID.fromString(text(item, "artifactId")),
                        text(item, "artifactType"), text(item, "contentHash"),
                        item.path("size").longValue(), text(item, "verificationId")));
            }
            if (new LinkedHashSet<>(result.stream().map(ArtifactClaim::artifactId).toList()).size()
                    != result.size()) {
                throw unavailable("WORKSPACE_JOURNEY_PARENT_ARTIFACT_CLAIMS_INVALID");
            }
            return List.copyOf(result);
        } catch (WorkspaceJourneyCapabilityUnavailableException error) {
            throw error;
        } catch (Exception error) {
            WorkspaceJourneyCapabilityUnavailableException rejected = unavailable(
                    "WORKSPACE_JOURNEY_PARENT_ARTIFACT_CLAIMS_INVALID");
            rejected.initCause(error);
            throw rejected;
        }
    }

    private Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> fields = node.fieldNames();
        fields.forEachRemaining(result::add);
        return result;
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw unavailable("WORKSPACE_JOURNEY_PARENT_ARTIFACT_CLAIMS_INVALID");
        }
        return value.textValue();
    }

    private UUID uuid(JsonNode node, String field) {
        return UUID.fromString(text(node, field));
    }

    private Long number(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong()) {
            throw unavailable("WORKSPACE_JOURNEY_PARENT_RECEIPT_PROVENANCE_INVALID");
        }
        return value.longValue();
    }

    private boolean sameDatabaseInstant(Instant stored, Instant encoded) {
        return Math.abs(Duration.between(stored, encoded).toNanos()) < 1_000;
    }

    private Command copy(Command command, ParentArtifactSet parents) {
        return new Command(
                command.workspaceId(), command.runId(), command.stepId(), command.stepKey(),
                command.binding(), command.scope(), command.authority(), parents,
                command.inputHash(), command.input(), command.expectedArtifacts(),
                command.requiredChecks());
    }

    private WorkspaceJourneyCapabilityUnavailableException unavailable(String code) {
        return new WorkspaceJourneyCapabilityUnavailableException(
                "unknown", code,
                com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler
                        .Disposition.NOT_EVALUATED);
    }

    private record ParentReceipt(
            UUID parentStepId,
            UUID parentTaskId,
            UUID receiptId,
            UUID boardId,
            String workerId,
            Long fencingToken,
            String capabilityId,
            String capabilityVersion,
            String inputHash,
            String outputHash,
            String outcome,
            Integer exitCode,
            String artifactsJson,
            String receiptVerifierId,
            String verificationEvidenceHash,
            Instant verifiedAt,
            String receiptDigest,
            String receiptJson
    ) {
    }

    private record ArtifactClaim(
            UUID artifactId,
            String artifactType,
            String contentHash,
            long size,
            String verificationId
    ) {
    }
}
