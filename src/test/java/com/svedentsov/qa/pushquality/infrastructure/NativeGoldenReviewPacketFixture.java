package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.*;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.*;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.*;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenReviewPacketPort.*;
import static org.assertj.core.api.Assertions.*;

/** Full-schema domain services plus actual HTTP transport; no real model and no dataset files. */
final class NativeGoldenReviewPacketFixture {
    private static final Duration WAIT = Duration.ofSeconds(45);

    /** Two genuine published DB versions: the request must keep the older, explicitly selected entry. */
    static com.fasterxml.jackson.databind.JsonNode createPinnedReference(DatabaseClient database,
        R2dbcTransactionManager transactions,ObjectMapper mapper,UUID project) {
        var dictionaries=new PostgresPushProjectDictionaryRepository(database,mapper,new PushProjectDictionaryCodec(),transactions);
        var type=com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType.EDITORIAL_LEXICON;
        UUID entryId=UUID.nameUUIDFromBytes((project+":selected-reference-entry").getBytes(StandardCharsets.UTF_8));
        UUID versionId=UUID.nameUUIDFromBytes((project+":pinned-reference-version").getBytes(StandardCharsets.UTF_8));
        var canonical=new PushEvaluatorQualityCanonicalizer(mapper);
        UUID base=null;
        for (int version=1;version<=2;version++) {
            var entries=List.of(
                new com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.DictionaryEntry(entryId,
                    "technical_"+UUID.randomUUID(),"revision_"+version,null),
                new com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.DictionaryEntry(UUID.randomUUID(),
                    "unselected_"+UUID.randomUUID(),"revision_"+version,null));
            String digest=canonical.sha256(Map.of("schemaVersion","push-project-dictionary-v2","type",type.name(),
                "displayName","Native review reference","description","Isolated integration reference","entries",entries));
            var draft=dictionaries.createDraft(new com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.CreateDictionaryDraftCommand(
                UUID.randomUUID(),project,type,"Native review reference","Isolated integration reference",base,entries,digest,
                hash("reference-create-"+version),hash("reference-request-"+version),"golden-test",Instant.now())).block(WAIT);
            base=version==1 ? versionId:UUID.randomUUID();
            dictionaries.publishDraft(new com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.PublishDictionaryDraftCommand(
                project,draft.id(),base,draft.revision(),hash("reference-publish-"+version),hash("reference-publication-"+version),
                "golden-test",Instant.now())).block(WAIT);
        }
        var input=mapper.createObjectNode().put("name","native_review_reference").put("source","PROJECT_REFERENCE")
            .put("required",true).put("referenceType",type.name()).put("referenceVersionId",versionId.toString());
        input.putArray("referenceEntryIds").add(entryId.toString());
        return input;
    }

    static void run(DatabaseClient database, R2dbcTransactionManager transactions, ObjectMapper mapper,
        UUID project, UUID program, PushGoldenDatasetPort.DatasetSummary target, UUID wave, UUID operator,
        UUID grant, String authorityHash,DatabaseClient runtime,R2dbcTransactionManager runtimeTransactions) throws Exception {
        assertThat(runtime.sql("SELECT current_user AS role").map((row,ignored)->row.get("role",String.class)).one().block(WAIT))
            .isEqualTo("qa_runtime");
        assertThat(runtime.sql("""
            SELECT has_table_privilege('qa_runtime','push_quality_golden_review_packets','UPDATE,DELETE,TRUNCATE') AS allowed
            """).map((row,ignored)->row.get("allowed",Boolean.class)).one().block(WAIT)).isFalse();
        assertThat(database.sql("""
            SELECT p.prosecdef AND NOT EXISTS(
                SELECT 1 FROM aclexplode(coalesce(p.proacl,acldefault('f',p.proowner))) a
                WHERE a.grantee=0 AND a.privilege_type='EXECUTE') AS bounded
            FROM pg_proc p WHERE p.oid='public.lock_native_golden_review_packet_v836(uuid,uuid,uuid,text,uuid,bigint,uuid)'::regprocedure
            """).map((row,ignored)->row.get("bounded",Boolean.class)).one().block(WAIT)).isTrue();
        var annotations = new PostgresPushGoldenDatasetAnnotationRepository(runtime, mapper, runtimeTransactions);
        var inference = new PostgresPushGoldenInferenceRepository(runtime, runtimeTransactions);
        var protocol = new PushGoldenInferenceProtocol();
        var packetsProtocol = new PushGoldenReviewPacketProtocol(mapper);
        var packets = new PostgresPushGoldenReviewPacketRepository(runtime, runtimeTransactions, inference, annotations, protocol, packetsProtocol);
        var authority = new PostgresPushGoldenAiAuthorityRepository(runtime,mapper,runtimeTransactions);
        var planning = new PostgresPushGoldenReviewPlanningRepository(runtime);
        var configurations = new PostgresPushGoldenInferenceSettingsRepository(runtime,runtimeTransactions);
        var waves = new PostgresPushGoldenReviewWaveRepository(runtime,runtimeTransactions);
        var planner = new PushGoldenReviewPacketPlanner(planning,authority,configurations,waves,new PostgresPushQualityDatasetArtifactStore(runtime),
            new PostgresPushProjectDictionaryRepository(runtime,mapper,new PushProjectDictionaryCodec(),runtimeTransactions),
            packetsProtocol,protocol,mapper);
        var source = database.sql("""
                SELECT a.id,a.unit_id,u.frozen_input_hash FROM push_quality_golden_dataset_assignments a
                JOIN push_quality_golden_dataset_annotation_units u ON u.id=a.unit_id
                WHERE a.wave_id=:wave AND a.assignment_role='REVIEWER_A' ORDER BY u.ordinal,a.id LIMIT 6
                """).bind("wave", wave).map((row, ignored) -> new Member(1,row.get("id", UUID.class),row.get("unit_id", UUID.class),
                "case_" + row.get("id", UUID.class).toString().replace("-", ""),row.get("frozen_input_hash", String.class)))
            .all().collectList().block(WAIT);
        assertThat(source).hasSize(6);
        var runs = new PostgresPushGoldenPipelineRunRepository(runtime, runtimeTransactions);
        var now = Instant.now();
        var run = runs.startOrResume(new PushGoldenPipelineRunPort.StartCommand(UUID.randomUUID(),project,program,
            hash("packet-config"),hash("packet-request"),hash("packet-key"),"native-packet-execution-test",UUID.randomUUID(),1,
            now,now.plusSeconds(600))).block(WAIT);
        var lease = new Lease(project,program,run.id(),run.workerId(),run.fencingToken(),run.fenceGeneration());
        waves.begin(lease,new PushGoldenReviewWavePort.Configuration(wave,target.id(),operator,2,5)).block(WAIT);
        var members = members(source.subList(0,2));
        var settings=new Settings("LOCAL_AI","native-review-fixture",32768,8192,new BigDecimal("0.35"),5);
        assertThatThrownBy(() -> planner.next(lease,target.id(),wave,"REVIEWER_A").block(WAIT))
            .isInstanceOf(PushQualityFailure.class).hasMessage("GOLDEN_INFERENCE_SETTINGS_NOT_FROZEN");
        var grants=database.sql("""
                SELECT workflow_role,id FROM push_quality_golden_ai_principal_grants
                WHERE project_id=:project AND revoked_at IS NULL ORDER BY workflow_role
                """).bind("project",project).map((row,ignored)->Map.entry(row.get("workflow_role",String.class),row.get("id",UUID.class)))
            .all().collectList().block(WAIT);
        assertThat(grants).hasSize(5);
        for (var principal:grants) {
            var concurrent=Mono.zip(configurations.freeze(lease,target.id(),principal.getKey(),principal.getValue(),settings),
                configurations.freeze(lease,target.id(),principal.getKey(),principal.getValue(),settings)).block(WAIT);
            assertThat(concurrent.getT1().hash()).isEqualTo(concurrent.getT2().hash());
        }
        var differentSettings=new Settings(settings.provider(),settings.model(),settings.contextTokens(),settings.maximumOutputTokens(),
            new BigDecimal("0.36"),settings.timeoutSeconds());
        assertThatThrownBy(() -> configurations.freeze(lease,target.id(),"REVIEWER_A",grant,differentSettings).block(WAIT))
            .isInstanceOf(PushQualityFailure.class).hasMessage("GOLDEN_INFERENCE_SETTINGS_DRIFT");
        var staleLease=new Lease(project,program,run.id(),run.workerId(),UUID.randomUUID(),run.fenceGeneration());
        assertThatThrownBy(() -> configurations.freeze(staleLease,target.id(),"REVIEWER_A",grant,settings).block(WAIT))
            .isInstanceOf(PushQualityFailure.class).hasMessage("GOLDEN_INFERENCE_OWNER_FENCED");
        assertThatThrownBy(() -> planner.next(staleLease,target.id(),wave,"REVIEWER_A").block(WAIT))
            .isInstanceOf(PushQualityFailure.class).hasMessage("GOLDEN_INFERENCE_OWNER_FENCED");
        assertThatThrownBy(() -> waves.begin(lease,new PushGoldenReviewWavePort.Configuration(wave,target.id(),UUID.randomUUID(),2,5)).block(WAIT))
            .hasMessageContaining("GOLDEN_WAVE_EXECUTION_SCOPE_INVALID");
        var review = planner.next(lease,target.id(),wave,"REVIEWER_A").block(WAIT);
        assertThat(review).isNotNull();
        assertThat(review.members()).isEqualTo(members);
        assertThat(PushGoldenInferenceSettingsPort.fingerprint(review.request().settings()))
            .isEqualTo(PushGoldenInferenceSettingsPort.fingerprint(settings));
        for (String sql:List.of(
            "UPDATE push_quality_golden_inference_settings SET context_tokens=context_tokens WHERE run_id=:run",
            "DELETE FROM push_quality_golden_inference_settings WHERE run_id=:run")) {
            assertThatThrownBy(() -> database.sql(sql).bind("run",run.id()).fetch().rowsUpdated().block(WAIT))
                .hasMessageContaining("GOLDEN_INFERENCE_SETTINGS_IMMUTABLE");
        }
        assertThatThrownBy(() -> database.sql("DELETE FROM push_quality_golden_ai_role_instructions WHERE principal_grant_id=:grant")
            .bind("grant",grant).fetch().rowsUpdated().block(WAIT)).hasMessageContaining("GOLDEN_AI_INSTRUCTION_IMMUTABLE");
        var forbidden=inferenceRequestWithSettings(protocol,review.request(),differentSettings);
        assertThatThrownBy(() -> inference.prepare(lease,forbidden).block(WAIT))
            .hasMessageContaining("GOLDEN_INFERENCE_SETTINGS_NOT_FROZEN");
        var sentPrompts=new java.util.concurrent.CopyOnWriteArrayList<com.fasterxml.jackson.databind.JsonNode>();
        var workers = Executors.newVirtualThreadPerTaskExecutor();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.setExecutor(workers);
        var calls = new AtomicInteger();
        var responseMode = new AtomicInteger();
        server.createContext("/api/chat", exchange -> {
            calls.incrementAndGet();
            try {
                var body = mapper.readTree(exchange.getRequestBody().readAllBytes());
                sentPrompts.add(mapper.readTree(body.path("messages").path(1).path("content").asText()));
                if (responseMode.get()==2) return;
                var ids = body.path("format").path("properties").path("decisions").path("items").path("properties").path("caseId").path("enum");
                var decisions = mapper.createObjectNode().putArray("decisions");
                for (int i=ids.size()-1;i>=0;i--) decisions.addObject().put("caseId",ids.get(responseMode.get()==1 ? 0 : i).asText())
                    .put("label",(i==0) != (responseMode.get()==3) ? "PASS":"FAIL")
                    .put("rationale","Structured response for the exact fixture member.");
                byte[] response = mapper.writeValueAsBytes(Map.of("model",body.path("model").asText(),"done",true,"done_reason","stop",
                    "prompt_eval_count",40,"eval_count",25,"message",Map.of("role","assistant","content",
                        mapper.createObjectNode().set("decisions",decisions).toString())));
                exchange.getResponseHeaders().set("Content-Type","application/json");
                exchange.sendResponseHeaders(200,response.length);
                exchange.getResponseBody().write(response);
            } finally { exchange.close(); }
        });
        server.start();
        try {
            var transport = new HttpPushGoldenInferenceTransport(WebClient.builder(),
                "http://127.0.0.1:"+server.getAddress().getPort(),"LOCAL_AI");
            var executor = new PushGoldenReviewPacketExecutor(packets,new PushGoldenInferenceService(inference,transport,protocol));
            var prepared = packets.prepare(lease,review).block(WAIT);
            assertThatThrownBy(() -> runtime.sql("""
                SELECT id FROM public.lock_native_golden_review_packet_v836(:project,:program,:run,:worker,:token,:generation,:packet)
                """).bind("project",project).bind("program",program).bind("run",run.id()).bind("worker",run.workerId())
                .bind("token",UUID.randomUUID()).bind("generation",run.fenceGeneration()).bind("packet",prepared.id())
                .fetch().all().collectList().block(WAIT)).hasMessageContaining("GOLDEN_INFERENCE_OWNER_FENCED");
            assertThat(calls.get()).isZero();
            assertThat(prepared.members()).isEqualTo(members);
            assertThat(packets.prepare(lease,review).block(WAIT).id()).isEqualTo(prepared.id());
            assertThat(inference.request(project,review.request().operationId()).block(WAIT).bodySha256())
                .isEqualTo(review.request().bodySha256());
            assertThatThrownBy(() -> database.sql("""
                INSERT INTO push_quality_golden_review_packets(id,project_id,program_id,golden_dataset_id,wave_id,
                    role,principal_grant_id,initiated_by_user_id,context_hash,member_count)
                SELECT :newId,project_id,program_id,golden_dataset_id,wave_id,role,principal_grant_id,
                    initiated_by_user_id,context_hash,member_count FROM push_quality_golden_review_packets WHERE id=:packet
                """).bind("newId",UUID.randomUUID()).bind("packet",prepared.id()).fetch().rowsUpdated().block(WAIT))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
                .hasMessageContaining("GOLDEN_REVIEW_PACKET_INCOMPLETE");
            var changedMembers=new ArrayList<>(members);
            var first=members.getFirst();
            changedMembers.set(0,new Member(first.ordinal(),first.assignmentId(),first.unitId(),first.caseId(),hash("different-input")));
            var drift=new PreparedReview(wave,operator,review.request(),changedMembers);
            assertThatThrownBy(() -> packets.prepare(lease,drift).block(WAIT)).isInstanceOf(PushQualityFailure.class)
                .hasMessage("GOLDEN_REVIEW_PACKET_IDENTITY_DRIFT");
            assertThat(calls.get()).isZero();
            database.sql("""
                CREATE FUNCTION fixture_reject_packet_application() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN IF NEW.ordinal=2 THEN RAISE EXCEPTION 'NATIVE_PACKET_SYNTHETIC_APPLY_FAILURE' USING ERRCODE='23514'; END IF; RETURN NEW; END $$
                """).fetch().rowsUpdated().block(WAIT);
            database.sql("""
                CREATE TRIGGER z_fixture_packet_application_failure BEFORE INSERT ON push_quality_golden_review_packet_applications
                FOR EACH ROW EXECUTE FUNCTION fixture_reject_packet_application()
                """).fetch().rowsUpdated().block(WAIT);
            try {
                assertThatThrownBy(() -> executor.resume(lease,prepared.id()).block(WAIT))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
                assertThat(calls.get()).isOne();
                assertThat(inference.find(project,review.request().operationId()).block(WAIT).state()).isEqualTo(State.SUCCEEDED);
                assertThat(count(database,"push_quality_golden_dataset_votes",target.id())).isZero();
                assertThat(packets.find(project,prepared.id()).block(WAIT).applied()).isFalse();
            } finally {
                database.sql("DROP TRIGGER z_fixture_packet_application_failure ON push_quality_golden_review_packet_applications").fetch().rowsUpdated().block(WAIT);
                database.sql("DROP FUNCTION fixture_reject_packet_application()").fetch().rowsUpdated().block(WAIT);
            }
            var another = new PushGoldenReviewPacketExecutor(new PostgresPushGoldenReviewPacketRepository(runtime,runtimeTransactions,
                new PostgresPushGoldenInferenceRepository(runtime,runtimeTransactions),annotations,protocol,packetsProtocol),
                new PushGoldenInferenceService(inference,transport,protocol));
            var applied = Mono.zip(executor.resume(lease,prepared.id()),another.resume(lease,prepared.id())).block(WAIT);
            assertThat(applied.getT1().applied()).isTrue();
            assertThat(applied.getT2().applied()).isTrue();
            assertThat(calls.get()).as("saved response is applied without another HTTP call").isOne();
            assertThat(count(database,"push_quality_golden_dataset_votes",target.id())).isEqualTo(2);
            assertThat(executor.execute(lease,review).block(WAIT).applied()).isTrue();
            assertThat(calls.get()).isOne();

            responseMode.set(1);
            var rejectedReview = planner.next(lease,target.id(),wave,"REVIEWER_A").block(WAIT);
            var rejected = executor.execute(lease,rejectedReview).block(WAIT);
            assertThat(rejected.applied()).isFalse();
            assertThat(inference.find(project,rejected.operationId()).block(WAIT).state()).isEqualTo(State.REJECTED);
            responseMode.set(0);
            var retry = retry(protocol,rejectedReview);
            var retried = executor.execute(lease,retry).block(WAIT);
            assertThat(retried.id()).isEqualTo(rejected.id());
            assertThat(retried.applied()).isTrue();
            assertThat(retried.attempt()).isEqualTo(2);
            assertThat(calls.get()).isEqualTo(3);

            responseMode.set(2);
            var uncertainReview = planner.next(lease,target.id(),wave,"REVIEWER_A").block(WAIT);
            var uncertain = executor.execute(lease,uncertainReview).block(WAIT);
            assertThat(inference.find(project,uncertain.operationId()).block(WAIT).state()).isEqualTo(State.UNKNOWN);
            assertThat(executor.resume(lease,uncertain.id()).block(WAIT).applied()).isFalse();
            var forbiddenRetry = retry(protocol,uncertainReview);
            assertThatThrownBy(() -> executor.execute(lease,forbiddenRetry).block(WAIT)).isInstanceOf(PushQualityFailure.class)
                .hasMessage("GOLDEN_INFERENCE_RETRY_NOT_ADMISSIBLE");
            assertThat(calls.get()).isEqualTo(4);
            assertThat(count(database,"push_quality_golden_dataset_votes",target.id())).isEqualTo(4);
            assertThatThrownBy(() -> database.sql("""
                INSERT INTO push_quality_golden_review_packet_attempts(packet_id,attempt,operation_id) VALUES (:packet,2,:operation)
                """).bind("packet",uncertain.id()).bind("operation",prepared.operationId()).fetch().rowsUpdated().block(WAIT))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
                .hasMessageContaining("GOLDEN_REVIEW_PACKET_ATTEMPT_INVALID");
            assertThatThrownBy(() -> database.sql("""
                INSERT INTO push_quality_golden_review_packet_applications(packet_id,ordinal,operation_id,vote_id,execution_receipt_id)
                SELECT :packet,ordinal,:operation,vote_id,execution_receipt_id FROM push_quality_golden_review_packet_applications
                WHERE packet_id=:source AND ordinal=1
                """).bind("packet",uncertain.id()).bind("operation",uncertain.operationId()).bind("source",prepared.id())
                .fetch().rowsUpdated().block(WAIT))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
                .hasMessageContaining("GOLDEN_REVIEW_PACKET_APPLICATION_INVALID");
            assertThat(count(database,"push_quality_golden_dataset_votes",target.id())).isEqualTo(4);
            // The same native executor must work for the independent reviewer and adjudicator.
            responseMode.set(3);
            var reviewerB = planner.next(lease,target.id(),wave,"REVIEWER_B").block(WAIT);
            assertThat(executor.execute(lease,reviewerB).block(WAIT).applied()).isTrue();
            assertThat(count(database,"push_quality_golden_dataset_votes",target.id())).isEqualTo(6);
            assertThat(count(database,"push_quality_golden_dataset_oracles",target.id())).isZero();
            responseMode.set(0);
            var adjudication = planner.next(lease,target.id(),wave,"ADJUDICATOR").block(WAIT);
            assertThat(executor.execute(lease,adjudication).block(WAIT).applied()).isTrue();
            assertThat(executor.execute(lease,adjudication).block(WAIT).applied()).isTrue();
            assertThat(count(database,"push_quality_golden_dataset_votes",target.id())).isEqualTo(8);
            assertThat(count(database,"push_quality_golden_dataset_oracles",target.id())).isEqualTo(2);
            assertThat(calls.get()).isEqualTo(6);
            assertThat(sentPrompts.size()).isEqualTo(6);
            for (var prompt:sentPrompts) {
                boolean adjudicator="ADJUDICATOR".equals(prompt.path("role").asText());
                var roleGrant=grants.stream().filter(value -> value.getKey().equals(prompt.path("role").asText())).findFirst().orElseThrow();
                String storedInstruction=authority.instruction(project,roleGrant.getValue()).block(WAIT);
                assertThat(prompt.path("instruction").asText().equals(storedInstruction)).isTrue();
                assertThat(storedInstruction.contains("\r\n  Preserve CASE  ")).isTrue();
                assertThat(prompt.path("independence").path("blind").asBoolean()).isEqualTo(!adjudicator);
                assertThat(prompt.path("cases").size()).isEqualTo(2);
                for (var entry:prompt.path("cases")) {
                    assertThat(entry.has("primaryReviews")).isEqualTo(adjudicator);
                    assertThat(entry.has("oracle") || entry.has("sourceKey") || entry.has("sliceCodes") || entry.has("generatedIntent")).isFalse();
                    assertThat(entry.path("input").isObject()).isTrue();
                    if (adjudicator) assertThat(entry.path("primaryReviews").size()).isEqualTo(2);
                }
                assertThat(prompt.path("evaluator").path("definition").has("examples")).isFalse();
                assertThat(prompt.path("numericDecisionContract").path("threshold").asDouble()).isEqualTo(0.75);
                assertThat(prompt.path("numericDecisionContract").path("belowThresholdLabel").asText()).isEqualTo("FAIL");
                assertThat(prompt.path("numericDecisionContract").path("atOrAboveThresholdLabel").asText()).isEqualTo("PASS");
                var references=prompt.path("exactPublishedReferences");
                assertThat(references.size()).isEqualTo(1);
                var reference=references.get(0);
                assertThat(reference.path("versionId").asText()).isEqualTo(
                    UUID.nameUUIDFromBytes((project+":pinned-reference-version").getBytes(StandardCharsets.UTF_8)).toString());
                assertThat(reference.path("entries").size()).isEqualTo(1);
                assertThat(reference.path("entries").get(0).path("entryId").asText()).isEqualTo(
                    UUID.nameUUIDFromBytes((project+":selected-reference-entry").getBytes(StandardCharsets.UTF_8)).toString());
            }
        } finally {
            server.stop(0); workers.shutdownNow();
            runtime.sql("""
                UPDATE push_quality_golden_pipeline_runs SET status='CANCELLED',completed_at=clock_timestamp(),
                    updated_at=clock_timestamp(),revision=revision+1 WHERE id=:id AND status='RUNNING'
                """).bind("id",run.id()).fetch().rowsUpdated().block(WAIT);
        }
    }

    private static Request inferenceRequestWithSettings(PushGoldenInferenceProtocol protocol,Request previous,Settings settings) {
        var body=PushGoldenInferenceProtocol.parse(previous.body());
        return protocol.prepare(previous.binding(),settings,body.path("messages").path(1).path("content").asText(),body.path("format"));
    }

    private static PreparedReview retry(PushGoldenInferenceProtocol protocol,PreparedReview previous) {
        var binding=previous.request().binding();
        var next=new Binding(binding.projectId(),binding.programId(),binding.goldenDatasetId(),binding.evaluatorCode(),
            binding.evaluatorVersionId(),binding.stage(),binding.role(),binding.packetKey(),binding.attempt()+1,
            binding.principalGrantId(),binding.authorityManifestHash(),binding.referencesHash());
        var body=PushGoldenInferenceProtocol.parse(previous.request().body());
        return new PreparedReview(previous.waveId(),previous.initiatedByUserId(),protocol.prepare(next,previous.request().settings(),
            body.path("messages").path(1).path("content").asText(),body.path("format")),previous.members());
    }

    private static List<Member> members(List<Member> source) {
        var result=new ArrayList<Member>();
        for(var value:source)result.add(new Member(result.size()+1,value.assignmentId(),value.unitId(),value.caseId(),value.inputHash()));
        return List.copyOf(result);
    }

    private static long count(DatabaseClient database,String table,UUID dataset) {
        return database.sql("SELECT count(*) AS n FROM "+table+" WHERE golden_dataset_id=:dataset").bind("dataset",dataset)
            .map((row,ignored)->row.get("n",Long.class)).one().block(WAIT);
    }
    private static String hash(String value) { return PushEvaluatorQualityPolicyService.sha256Text(value); }
}
