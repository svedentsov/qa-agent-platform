package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsPort;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.pushquality.evaluatorquality.application.*;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenInferenceRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenInferenceSettingsRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenNativeWorkerRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenPipelineRunRepository;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real PostgreSQL/runtime-role recovery, with generated technical values only in memory and the isolated database.
 */
final class NativeGoldenControlRecoveryFixture {
    private static final Duration WAIT = Duration.ofMinutes(3);

    static void verify(NativeGoldenControlFixture.Components components, DatabaseClient db, R2dbcTransactionManager tx, ObjectMapper mapper,
                       PushGoldenNativeWorkerPort.Work work, AtomicInteger calls, PushGoldenNativeAdmissionService admission, PushGoldenNativeWorkerProcessor worker, boolean proven) {
        var project = work.lease().projectId();
        var program = work.lease().programId();
        var controls = components.controls();
        var journal = new PostgresPushGoldenInferenceRepository(db, tx);
        var queue = new PostgresPushGoldenNativeWorkerRepository(db, tx);
        var runs = new PostgresPushGoldenPipelineRunRepository(db, tx);
        assertThat(components.service().advance(work).block(WAIT)).isEqualTo(PushGoldenNativeControlService.Disposition.PROGRESSED);
        var first = controls.find(work).block(WAIT);
        assertThat(first.accepted()).isEqualTo(10);
        var retained = controls.members(first.id()).filter(member -> member.itemId() != null).collectList().block(WAIT);
        var successful = journal.history(project, work.goldenDatasetId(), 100, null).filter(op -> op.binding().stage().equals("CONTROL")).next().block(WAIT);
        var request = journal.request(project, successful.id()).block(WAIT);
        var body = PushGoldenInferenceProtocol.parse(request.body());
        var prompt = (ObjectNode) PushGoldenInferenceProtocol.parse(body.path("messages").path(1).path("content").asText()
            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var selected = IntStream.rangeClosed(11, 20).boxed().toList();
        var requested = prompt.putArray("requestedCases");
        for (int ordinal : selected)
            requested.addObject().put("caseId", "control_" + ordinal)
                .put("expectedVerdict", ordinal % 2 == 1 ? "PASS" : "REVIEW").put("knownRejectedRounds", 0);
        var schema = body.path("format").deepCopy();
        int index = 11;
        for (var variant : schema.path("properties").path("rows").path("items").path("oneOf")) {
            var fields = (ObjectNode) variant.path("properties");
            fields.putObject("caseId").put("const", "control_" + index++);
            for (String field : java.util.List.of("title", "body", "rationale", "insightTitle", "insightDescription")) {
                var value = (ObjectNode) fields.path(field);
                value.remove("not");
                value.put("maxLength", 10000);
            }
        }
        var b = request.binding();
        var refused = new PushGoldenInferenceProtocol().prepare(new Binding(project, program, work.goldenDatasetId(), b.evaluatorCode(),
            b.evaluatorVersionId(), "CONTROL", "QA_LEAD", PushEvaluatorQualityPolicyService.sha256Text("refused:" + first.id()), 1,
            b.principalGrantId(), b.authorityManifestHash(), b.referencesHash()), request.settings(), prompt.toString(), schema);
        controls.inTransaction(work, () -> journal.prepare(work.lease(), refused).then(controls.reserve(first.id(), UUID.randomUUID(), refused.operationId(), selected))).block(WAIT);
        assertThat(components.service().advance(work).block(WAIT)).isEqualTo(PushGoldenNativeControlService.Disposition.FAILED);
        var failed = controls.find(work).block(WAIT);
        assertThat(failed.state()).isEqualTo("FAILED");
        assertThat(failed.accepted()).isEqualTo(10);
        queue.renewAndProject(work, Duration.ofSeconds(90)).then(queue.defer(work, null, Duration.ZERO)).then(queue.finishNativeRun(work)).block(WAIT);
        assertThat(runs.find(project, work.lease().runId()).block(WAIT).status()).isEqualTo("FAILED");
        var response = journal.response(project, refused.operationId()).block(WAIT);
        assertThat(response.outcome()).isEqualTo(State.UNKNOWN);
        assertThat(calls.get()).isEqualTo(26);
        assertThatThrownBy(() -> db.sql("UPDATE push_quality_golden_native_controls SET state='GENERATING',failure_code=NULL WHERE id=:id")
            .bind("id", failed.id()).fetch().rowsUpdated().block(WAIT)).hasMessageContaining("GOLDEN_NATIVE_CONTROL_IMMUTABLE");
        assertThatThrownBy(() -> db.sql("UPDATE push_quality_golden_native_control_members SET attempts=attempts+1 WHERE control_id=:id AND ordinal=11")
            .bind("id", failed.id()).fetch().rowsUpdated().block(WAIT)).hasMessageContaining("GOLDEN_NATIVE_CONTROL_MEMBER_IMMUTABLE");

        // Project defaults changed after the failure: recovery still uses the frozen five roles.
        var configured = new PostgresPushEvaluatorLlmSettingsRepository(db, tx);
        var defaults = configured.findProject(project).block(WAIT);
        var scope = controls.scope(work).block(WAIT);
        configured.appendProject(project, defaults == null ? 0 : defaults.revision(),
            new PushEvaluatorLlmSettingsPort.Values(com.svedentsov.qa.pushquality.domain.PushLlmProvider.OLLAMA, "changed-after-refusal", BigDecimal.ONE),
            scope.actor().toString()).block(WAIT);
        String key = "native-control-recovery-" + UUID.randomUUID();
        var starts = Mono.zip(admission.start(project, program, key), admission.start(project, program, key)).block(WAIT);
        var successor = starts.getT1();
        assertThat(starts.getT2().id()).isEqualTo(successor.id());
        var next = new PushGoldenNativeWorkerPort.Work(new Lease(project, program, successor.id(), successor.workerId(), successor.fencingToken(), successor.fenceGeneration()),
            work.goldenDatasetId(), null);
        var frozen = new PostgresPushGoldenInferenceSettingsRepository(db, tx).require(next.lease(), next.goldenDatasetId(), "QA_LEAD").block(WAIT);
        assertThat(frozen.settings()).isEqualTo(request.settings());
        var recovery = controls.recovery(next, first.candidateId()).block(WAIT);
        assertThat(recovery.proven()).isEqualTo(proven);
        UUID nextId = PushStableIds.forFact(first.candidateId(), "native-independent-control", successor.id().toString());
        assertThatThrownBy(() -> controls.inTransaction(next, () -> controls.recover(next, nextId, first.candidateId(),
            new PushGoldenNativeControlPort.Recovery(first.id(), first.datasetId(), refused.operationId(), "0".repeat(64), true, null))).block(WAIT))
            .hasMessageContaining("GOLDEN_NATIVE_CONTROL_RECOVERY_NOT_PROVEN");
        assertThatThrownBy(() -> controls.inTransaction(next, () -> controls.initialize(next, nextId, first.datasetId(), first.candidateId())).block(WAIT))
            .hasMessageContaining("GOLDEN_NATIVE_CONTROL_RECOVERY_REQUIRED");
        if (!proven) {
            assertThatThrownBy(() -> components.restart().get().service().advance(next).block(WAIT))
                .hasMessage("GOLDEN_NATIVE_CONTROL_RECOVERY_NOT_PROVEN");
            assertThat(controls.find(next).block(WAIT)).isNull();
            assertThat(calls.get()).isEqualTo(26);
            assertThat(worker.processNext().block(WAIT)).isTrue();
            assertThat(runs.find(project, successor.id()).block(WAIT).status()).isEqualTo("FAILED");
            assertThat(db.sql("SELECT previous_control_id FROM push_quality_golden_native_control_recovery_blocks WHERE run_id=:id")
                .bind("id", successor.id()).map((row, meta) -> row.get("previous_control_id", UUID.class)).one().block(WAIT)).isEqualTo(failed.id());
            return;
        }
        var restarted = components.restart().get();
        Mono.zip(restarted.service().advance(next), restarted.service().advance(next)).block(WAIT);
        var resumed = controls.find(next).block(WAIT);
        assertThat(resumed.datasetId()).isEqualTo(first.datasetId());
        assertThat(resumed.candidateId()).isEqualTo(first.candidateId());
        assertThat(resumed.accepted()).isBetween(20, 30);
        assertThat(controls.members(resumed.id()).filter(member -> member.ordinal() <= 10).collectList().block(WAIT)).isEqualTo(retained);
        assertThat(controls.find(work).block(WAIT)).isEqualTo(failed);
        assertThat(journal.response(project, refused.operationId()).block(WAIT).bodySha256()).isEqualTo(response.bodySha256());
        UUID recoveredOperation = db.sql("SELECT operation_id FROM push_quality_golden_native_control_packets WHERE control_id=:id AND packet_number=1")
            .bind("id", resumed.id()).map((row, meta) -> row.get("operation_id", UUID.class)).one().block(WAIT);
        var recoveredPacket = journal.find(project, recoveredOperation).block(WAIT);
        assertThat(recoveredPacket.binding().attempt()).isEqualTo(1);
        assertThat(recoveredPacket.settings()).isEqualTo(request.settings());
        assertThat(calls.get()).isEqualTo(25 + resumed.accepted() / 10);
        assertThat(db.sql("SELECT count(DISTINCT dataset_id) AS n FROM push_quality_golden_native_controls WHERE candidate_id=:id")
            .bind("id", first.candidateId()).map((row, meta) -> row.get("n", Long.class)).one().block(WAIT)).isOne();
        NativeGoldenControlFixture.verifyGeneration(restarted, db, mapper, next, calls, false, 37, 11);
        assertThat(components.datasets().listItems(project, first.datasetId()).count().block(WAIT)).isEqualTo(120);
        assertThat(controls.find(work).block(WAIT)).isEqualTo(failed);
    }
}
