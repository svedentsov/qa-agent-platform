package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.pushquality.evaluatorquality.application.*;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenReviewPacketPort.*;

/** All database changes are short transactions; provider HTTP runs outside them. */
@Repository
public class PostgresPushGoldenReviewPacketRepository implements PushGoldenReviewPacketPort {
    private final DatabaseClient database;
    private final TransactionalOperator transactions;
    private final PushGoldenInferencePort inference;
    private final PushGoldenDatasetAnnotationPort annotations;
    private final PushGoldenInferenceProtocol inferenceProtocol;
    private final PushGoldenReviewPacketProtocol protocol;

    public PostgresPushGoldenReviewPacketRepository(DatabaseClient database, ReactiveTransactionManager manager,
        PushGoldenInferencePort inference, PushGoldenDatasetAnnotationPort annotations,
        PushGoldenInferenceProtocol inferenceProtocol, PushGoldenReviewPacketProtocol protocol) {
        this.database = database;
        this.transactions = TransactionalOperator.create(manager);
        this.inference = inference;
        this.annotations = annotations;
        this.inferenceProtocol = inferenceProtocol;
        this.protocol = protocol;
    }

    @Override
    public Mono<Packet> prepare(PushGoldenInferencePort.Lease lease, PreparedReview review) {
        return transactions.transactional(Mono.defer(() -> {
            protocol.validate(review);
            UUID id = protocol.packetId(review);
            String contextHash = protocol.contextHash(review);
            var binding = review.request().binding();
            if (!binding.projectId().equals(lease.projectId()) || !binding.programId().equals(lease.programId()))
                return Mono.error(conflict("GOLDEN_REVIEW_PACKET_SCOPE_INVALID"));
            return requireLease(lease).then(find(lease.projectId(), id))
                .flatMap(existing -> !existing.contextHash().equals(contextHash)
                    ? Mono.<Packet>error(conflict("GOLDEN_REVIEW_PACKET_IDENTITY_DRIFT"))
                    : existing.applied() ? Mono.just(existing)
                        : linkAttempt(lease, id, review).then(find(lease.projectId(), id)))
                .switchIfEmpty(Mono.defer(() -> requireMembership(review)
                    .then(inference.prepare(lease, review.request()))
                    .then(database.sql("""
                        INSERT INTO push_quality_golden_review_packets(id,project_id,program_id,golden_dataset_id,wave_id,
                            role,principal_grant_id,initiated_by_user_id,context_hash,member_count)
                        VALUES (:id,:project,:program,:dataset,:wave,:role,:grant,:actor,:context,:members)
                        """).bind("id", id).bind("project", binding.projectId()).bind("program", binding.programId())
                        .bind("dataset", binding.goldenDatasetId()).bind("wave", review.waveId()).bind("role", binding.role())
                        .bind("grant", binding.principalGrantId()).bind("actor", review.initiatedByUserId())
                        .bind("context", contextHash).bind("members", review.members().size()).fetch().rowsUpdated())
                    .thenMany(Flux.fromIterable(review.members()).concatMap(member -> database.sql("""
                        INSERT INTO push_quality_golden_review_packet_members(packet_id,ordinal,assignment_id,unit_id,case_id,input_hash)
                        VALUES (:packet,:ordinal,:assignment,:unit,:case,:hash)
                        """).bind("packet", id).bind("ordinal", member.ordinal()).bind("assignment", member.assignmentId())
                        .bind("unit", member.unitId()).bind("case", member.caseId()).bind("hash", member.inputHash())
                        .fetch().rowsUpdated()))
                    .then(linkAttempt(lease, id, review)).then(find(lease.projectId(), id))));
        }));
    }

    private Mono<Void> linkAttempt(PushGoldenInferencePort.Lease lease, UUID packetId, PreparedReview review) {
        return inference.prepare(lease, review.request()).then(database.sql("""
                INSERT INTO push_quality_golden_review_packet_attempts(packet_id,attempt,operation_id)
                VALUES (:packet,:attempt,:operation) ON CONFLICT (packet_id,attempt) DO NOTHING
                """).bind("packet", packetId).bind("attempt", review.request().binding().attempt())
            .bind("operation", review.request().operationId()).fetch().rowsUpdated()).then();
    }

    private Mono<Void> requireMembership(PreparedReview review) {
        var binding = review.request().binding();
        return Flux.fromIterable(review.members()).concatMap(member -> database.sql("""
                SELECT a.id FROM push_quality_golden_dataset_assignments a
                JOIN push_quality_golden_dataset_annotation_units u ON u.id=a.unit_id AND u.wave_id=a.wave_id
                JOIN push_quality_golden_dataset_waves w ON w.id=u.wave_id AND w.golden_dataset_id=a.golden_dataset_id
                JOIN push_quality_golden_datasets d ON d.id=a.golden_dataset_id AND d.project_id=a.project_id
                JOIN push_quality_golden_ai_principal_grants g ON g.principal_user_id=a.participant_user_id
                    AND g.project_id=a.project_id AND g.workflow_role=a.assignment_role
                WHERE a.id=:assignment AND a.unit_id=:unit AND a.wave_id=:wave AND a.project_id=:project
                  AND a.golden_dataset_id=:dataset AND d.program_id=:program AND a.assignment_role=:role
                  AND g.id=:grant AND g.revoked_at IS NULL AND u.frozen_input_hash=:hash
                  AND d.anchor_evaluator_version_id=:version AND d.authority_model='AI_OPERATED'
                  AND d.authority_manifest_hash=:authority AND a.status IN ('AVAILABLE','CLAIMED','EXPIRED')
                  AND ((:role <> 'ADJUDICATOR' AND w.status IN ('LABELING','ADJUDICATING')
                      AND u.assignment_state IN ('AVAILABLE','CLAIMED'))
                    OR (:role = 'ADJUDICATOR' AND w.status='ADJUDICATING' AND u.assignment_state='DISAGREEMENT'))
                  AND public.push_quality_golden_curator_allowed_v761(:actor,:project)
                FOR SHARE OF a,u,w,d,g
                """).bind("assignment", member.assignmentId()).bind("unit", member.unitId()).bind("wave", review.waveId())
                .bind("project", binding.projectId()).bind("dataset", binding.goldenDatasetId()).bind("program", binding.programId())
                .bind("role", binding.role()).bind("grant", binding.principalGrantId()).bind("hash", member.inputHash())
                .bind("version", binding.evaluatorVersionId()).bind("authority", binding.authorityManifestHash())
                .bind("actor", review.initiatedByUserId()).map((row, ignored) -> row.get("id", UUID.class)).one()
                .switchIfEmpty(Mono.error(conflict("GOLDEN_REVIEW_PACKET_MEMBERSHIP_INVALID"))))
            .then();
    }

    @Override
    public Mono<Packet> find(UUID projectId, UUID packetId) {
        return database.sql("""
                SELECT p.*, a.operation_id, a.attempt,
                    (SELECT count(*) FROM push_quality_golden_review_packet_applications applied WHERE applied.packet_id=p.id) AS applied_count
                FROM push_quality_golden_review_packets p
                JOIN LATERAL (SELECT operation_id,attempt FROM push_quality_golden_review_packet_attempts
                    WHERE packet_id=p.id ORDER BY attempt DESC LIMIT 1) a ON TRUE
                WHERE p.id=:id AND p.project_id=:project
                """).bind("id", packetId).bind("project", projectId).map((row, ignored) -> {
                long applied = row.get("applied_count", Long.class);
                int count = row.get("member_count", Integer.class);
                if (applied != 0 && applied != count) throw conflict("GOLDEN_REVIEW_PACKET_PARTIAL_APPLICATION");
                return new Packet(row.get("id", UUID.class), projectId, row.get("program_id", UUID.class),
                    row.get("golden_dataset_id", UUID.class), row.get("wave_id", UUID.class), row.get("role", String.class),
                    row.get("principal_grant_id", UUID.class), row.get("initiated_by_user_id", UUID.class),
                    row.get("context_hash", String.class), row.get("operation_id", UUID.class), row.get("attempt", Short.class).intValue(),
                    List.of(), applied == count, row.get("created_at", OffsetDateTime.class).toInstant());
            }).one().flatMap(packet -> members(packetId).map(members -> new Packet(packet.id(), packet.projectId(), packet.programId(),
                packet.goldenDatasetId(), packet.waveId(), packet.role(), packet.principalGrantId(), packet.initiatedByUserId(),
                packet.contextHash(), packet.operationId(), packet.attempt(), members, packet.applied(), packet.createdAt())));
    }

    private Mono<List<Member>> members(UUID packetId) {
        return database.sql("SELECT * FROM push_quality_golden_review_packet_members WHERE packet_id=:id ORDER BY ordinal")
            .bind("id", packetId).map((row, ignored) -> new Member(row.get("ordinal", Integer.class), row.get("assignment_id", UUID.class),
                row.get("unit_id", UUID.class), row.get("case_id", String.class), row.get("input_hash", String.class)))
            .all().collectList();
    }

    @Override
    public Mono<Packet> apply(PushGoldenInferencePort.Lease lease, UUID packetId) {
        return transactions.transactional(requireLease(lease).then(database.sql("""
                SELECT id FROM public.lock_native_golden_review_packet_v836(:project,:program,:run,:worker,:token,:generation,:id)
                """).bind("id", packetId).bind("project", lease.projectId()).bind("program", lease.programId())
                .bind("run",lease.runId()).bind("worker",lease.workerId()).bind("token",lease.fencingToken())
                .bind("generation",lease.fenceGeneration())
                .map((row, ignored) -> row.get("id", UUID.class)).one()
                .switchIfEmpty(Mono.error(conflict("GOLDEN_REVIEW_PACKET_NOT_FOUND"))))
            .then(find(lease.projectId(), packetId)).flatMap(packet -> packet.applied() ? Mono.just(packet)
                : inference.find(lease.projectId(), packet.operationId())
                    .filter(operation -> operation.state() == PushGoldenInferencePort.State.SUCCEEDED)
                    .switchIfEmpty(Mono.error(conflict("GOLDEN_REVIEW_PACKET_RESPONSE_NOT_READY")))
                    .then(inference.response(lease.projectId(), packet.operationId()))
                    .switchIfEmpty(Mono.error(conflict("GOLDEN_REVIEW_PACKET_RESPONSE_MISSING")))
                    .flatMap(response -> applyResponse(lease, packet, response))
                    .then(find(lease.projectId(), packetId))));
    }

    private Mono<Void> applyResponse(PushGoldenInferencePort.Lease lease, Packet packet, PushGoldenInferencePort.Response response) {
        JsonNode output = PushGoldenInferenceProtocol.parse(inferenceProtocol.content(response).getBytes(StandardCharsets.UTF_8));
        Map<String, JsonNode> decisions = new HashMap<>();
        for (JsonNode decision : output.path("decisions")) {
            if (decisions.put(decision.path("caseId").asText(), decision) != null)
                return Mono.error(conflict("GOLDEN_REVIEW_PACKET_RESPONSE_MEMBERS_INVALID"));
        }
        if (decisions.size() != packet.members().size()
            || packet.members().stream().anyMatch(member -> !decisions.containsKey(member.caseId())))
            return Mono.error(conflict("GOLDEN_REVIEW_PACKET_RESPONSE_MEMBERS_INVALID"));
        String leaseHash = hash("native-review-apply:" + packet.id() + ":" + UUID.randomUUID());
        var claim = new PushGoldenDatasetAnnotationPort.ClaimAssignment(packet.projectId(), packet.goldenDatasetId(),
            packet.initiatedByUserId(), "ADJUDICATOR".equals(packet.role()), leaseHash, Duration.ofMinutes(5),
            Instant.now(), packet.principalGrantId());
        return annotations.claimExactPacket(lease, claim, packet.members().stream().map(Member::assignmentId).toList())
            .flatMapMany(assignments -> Flux.fromIterable(packet.members()).concatMap(member -> {
                var assignment = assignments.stream().filter(value -> value.id().equals(member.assignmentId())).findFirst().orElseThrow();
                JsonNode decision = decisions.get(member.caseId());
                String label = decision.path("label").asText();
                String rationale = decision.path("rationale").asText().trim();
                if (!("PASS".equals(label) || "FAIL".equals(label)) || rationale.isEmpty() || rationale.length() > 2000)
                    return Mono.error(conflict("GOLDEN_REVIEW_PACKET_DECISION_INVALID"));
                String keyHash = hash("native-review-vote:" + packet.operationId() + ":" + member.caseId());
                UUID voteId = PushStableIds.forFact(member.unitId(), "golden-dataset-vote", packet.principalGrantId() + ":" + keyHash);
                UUID receiptId = PushStableIds.forFact(packet.operationId(), "native-review-vote-receipt", member.caseId());
                var execution = new PushGoldenAiExecution(receiptId, packet.principalGrantId(),
                    "platform-golden-inference:" + packet.operationId(), member.inputHash(), "RUNTIME_VERIFIED");
                String fingerprint = hash("native-review-vote-v1:" + packet.operationId() + ":" + member.assignmentId()
                    + ":" + assignment.aggregateRevision() + ":" + keyHash + ":" + response.bodySha256());
                return annotations.submit(new PushGoldenDatasetAnnotationPort.SubmitVote(voteId, packet.projectId(), packet.goldenDatasetId(),
                        member.unitId(), packet.initiatedByUserId(), claim.adjudicator(), assignment.aggregateRevision(), leaseHash,
                        label, rationale, fingerprint, keyHash, packet.operationId(), Instant.now(), execution))
                    .switchIfEmpty(Mono.error(conflict("GOLDEN_REVIEW_PACKET_VOTE_NOT_APPLIED")))
                    .then(database.sql("""
                        INSERT INTO push_quality_golden_review_packet_applications(packet_id,ordinal,operation_id,vote_id,execution_receipt_id)
                        VALUES (:packet,:ordinal,:operation,:vote,:receipt)
                        """).bind("packet", packet.id()).bind("ordinal", member.ordinal()).bind("operation", packet.operationId())
                        .bind("vote", voteId).bind("receipt", receiptId).fetch().rowsUpdated());
            })).then();
    }

    private Mono<Void> requireLease(PushGoldenInferencePort.Lease lease) {
        return database.sql("""
                SELECT id FROM push_quality_golden_pipeline_runs WHERE id=:run AND project_id=:project AND program_id=:program
                    AND worker_id=:worker AND fencing_token=:token AND fence_generation=:generation
                    AND status='RUNNING' AND lease_until>clock_timestamp() FOR UPDATE
                """).bind("run", lease.runId()).bind("project", lease.projectId()).bind("program", lease.programId())
            .bind("worker", lease.workerId()).bind("token", lease.fencingToken()).bind("generation", lease.fenceGeneration())
            .map((row, ignored) -> row.get("id", UUID.class)).one()
            .switchIfEmpty(Mono.error(conflict("GOLDEN_REVIEW_PACKET_OWNER_LOST"))).then();
    }

    private static String hash(String value) { return PushEvaluatorQualityPolicyService.sha256Text(value); }
    private static PushQualityFailure conflict(String code) { return new PushQualityFailure(CONFLICT, code); }
}
