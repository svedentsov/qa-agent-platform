package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantSkillInvocation;
import com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.CanaryPlan;
import com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.CandidateVersion;
import com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.ImprovementScope;
import com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryRepository;
import com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryService;
import com.svedentsov.qa.skills.application.SkillRuntimeVersionSelector.SelectionRequest;
import com.svedentsov.qa.skills.application.SkillService;
import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.RowsFetchSpec;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentLearningSkillCanaryExecutorTest {

    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final UUID CANDIDATE_ID = uuid("candidate");
    private static final UUID REVISION_ID = uuid("revision");
    private static final UUID SKILL_ID = uuid("skill");
    private static final UUID BASELINE_VERSION_ID = uuid("baseline-version");
    private static final UUID PLAN_ID = uuid("plan");
    private static final String SKILL_MD = "# Canary skill\n\nUse exact immutable evidence.\n";

    @Test
    void preparesBindsAndSelectsTheExactCanarySkillVersion() throws Exception {
        AgentLearningCandidateRepository candidates = mock(AgentLearningCandidateRepository.class);
        AgentLearningCandidateRevisionRepository revisions =
            mock(AgentLearningCandidateRevisionRepository.class);
        AgentLearningEvaluationRunRepository evaluations =
            mock(AgentLearningEvaluationRunRepository.class);
        CanaryRepository canaries = mock(CanaryRepository.class);
        CanaryService canaryService = mock(CanaryService.class);
        SkillService skills = mock(SkillService.class);
        FakeExecutionDatabase executionDatabase = new FakeExecutionDatabase();
        AgentLearningCandidate candidate = candidate();
        AgentLearningCandidateRevision revision = revision(candidate);
        AgentLearningEvaluationRun evaluation = evaluation(candidate);
        CanaryPlan plan = plan(candidate);
        UUID candidateVersionId = UUID.nameUUIDFromBytes((
            "agent-learning-canary-skill:" + candidate.getId() + ":"
                + candidate.getFrozenArtifactHash()).getBytes(StandardCharsets.UTF_8));
        AssistantSkillInvocation materialized = invocation(
            SKILL_ID, candidateVersionId, SKILL_MD, "valid");
        AssistantSkillInvocation baseline = invocation(
            SKILL_ID, BASELINE_VERSION_ID, "# Baseline\n", "valid");

        when(revisions.findById(REVISION_ID)).thenReturn(Mono.just(revision));
        when(evaluations.findByCandidateIdOrderByCreatedAtDesc(CANDIDATE_ID))
            .thenReturn(Flux.just(evaluation));
        when(skills.ensureCanaryVersion(
            SKILL_ID, candidateVersionId, BASELINE_VERSION_ID, SKILL_MD,
            CANDIDATE_ID, candidate.getFrozenArtifactHash())).thenReturn(Mono.just(materialized));
        when(candidates.findByStatusOrderByCreatedAtDesc(AgentLearningCandidateStatus.CANARY.name()))
            .thenReturn(Flux.just(candidate));
        when(canaries.findActivePlansForCandidate(CANDIDATE_ID)).thenReturn(Flux.just(plan));
        when(skills.resolveSkillInvocationById(SKILL_ID, BASELINE_VERSION_ID))
            .thenReturn(Mono.just(baseline));
        when(skills.resolveSkillInvocationById(SKILL_ID, candidateVersionId))
            .thenReturn(Mono.just(materialized));
        selectCandidate(canaryService);

        AgentLearningSkillCanaryExecutor executor = new AgentLearningSkillCanaryExecutor(
            candidates, revisions, evaluations, canaries, canaryService, skills,
            executionDatabase.database(), MAPPER);

        var prepared = executor.prepare(candidate).block();
        assertThat(prepared).isNotNull();
        assertThat(prepared.skillId()).isEqualTo(SKILL_ID);
        assertThat(prepared.baselineVersionId()).isEqualTo(BASELINE_VERSION_ID);
        assertThat(prepared.candidateVersionId()).isEqualTo(candidateVersionId);
        executor.bind(plan, prepared).block();

        AssistantSkillInvocation selected = executor.select(new SelectionRequest(
            "agent-qa", uuid("runtime-run"), baseline)).block();
        assertThat(selected).isEqualTo(materialized);
        assertThat(executionDatabase.executionHash.get()).matches("[0-9a-f]{64}");
    }

    @Test
    void rejectsUnsupportedOrUnverifiablePreparationInputs() throws Exception {
        AgentLearningCandidateRepository candidates = mock(AgentLearningCandidateRepository.class);
        AgentLearningCandidateRevisionRepository revisions =
            mock(AgentLearningCandidateRevisionRepository.class);
        AgentLearningEvaluationRunRepository evaluations =
            mock(AgentLearningEvaluationRunRepository.class);
        SkillService skills = mock(SkillService.class);
        AgentLearningSkillCanaryExecutor executor = new AgentLearningSkillCanaryExecutor(
            candidates, revisions, evaluations, mock(CanaryRepository.class),
            mock(CanaryService.class), skills, new FakeExecutionDatabase().database(), MAPPER);

        AgentLearningCandidate unsupported = candidate();
        unsupported.setCandidateType(AgentLearningCandidateType.MEMORY_ENTRY.name());
        assertConflict(executor.prepare(unsupported), "SKILL_PATCH");

        AgentLearningCandidate noRevision = candidate();
        noRevision.setFrozenCandidateRevisionId(null);
        assertConflict(executor.prepare(noRevision), "РІРµСЂСЃРёРё");

        AgentLearningCandidate missingRevision = candidate();
        when(revisions.findById(REVISION_ID)).thenReturn(Mono.empty());
        assertConflict(executor.prepare(missingRevision), "РЅРµ РЅР°Р№РґРµРЅР°");

        AgentLearningCandidate corrupt = candidate();
        AgentLearningCandidateRevision corruptRevision = revision(corrupt);
        corruptRevision.setArtifactHash("f".repeat(64));
        when(revisions.findById(REVISION_ID)).thenReturn(Mono.just(corruptRevision));
        assertConflict(executor.prepare(corrupt), "РїРѕРІСЂРµР¶РґРµРЅР°");

        AgentLearningCandidate noProof = candidate();
        when(revisions.findById(REVISION_ID)).thenReturn(Mono.just(revision(noProof)));
        when(evaluations.findByCandidateIdOrderByCreatedAtDesc(CANDIDATE_ID))
            .thenReturn(Flux.empty());
        assertConflict(executor.prepare(noProof), "СЂРµР·СѓР»СЊС‚Р°С‚Р° РѕС†РµРЅРєРё");
    }

    @Test
    void rejectsInvalidSelectionAndAmbiguousActivePlans() throws Exception {
        AgentLearningCandidateRepository candidates = mock(AgentLearningCandidateRepository.class);
        CanaryRepository canaries = mock(CanaryRepository.class);
        AgentLearningCandidate candidate = candidate();
        revision(candidate);
        CanaryPlan first = plan(candidate);
        CanaryPlan second = plan(candidate);
        when(candidates.findByStatusOrderByCreatedAtDesc(AgentLearningCandidateStatus.CANARY.name()))
            .thenReturn(Flux.just(candidate));
        when(canaries.findActivePlansForCandidate(CANDIDATE_ID)).thenReturn(Flux.just(first, second));
        FakeExecutionDatabase database = new FakeExecutionDatabase();
        database.seed(SKILL_ID, BASELINE_VERSION_ID, uuid("candidate-version"),
            candidate.getFrozenArtifactHash(), first);
        AgentLearningSkillCanaryExecutor executor = new AgentLearningSkillCanaryExecutor(
            candidates, mock(AgentLearningCandidateRevisionRepository.class),
            mock(AgentLearningEvaluationRunRepository.class), canaries, mock(CanaryService.class),
            mock(SkillService.class), database.database(), MAPPER);

        AssistantSkillInvocation invalid = new AssistantSkillInvocation(
            "not-a-uuid", "skill", "description", "content", null, "1");
        assertThatThrownBy(() -> executor.select(
            new SelectionRequest("agent", uuid("run-invalid"), invalid)).block())
            .isInstanceOf(IllegalArgumentException.class);

        AssistantSkillInvocation defaultSkill = invocation(
            SKILL_ID, BASELINE_VERSION_ID, "baseline", "valid");
        assertThatThrownBy(() -> executor.select(
            new SelectionRequest("agent", uuid("run-ambiguous"), defaultSkill)).block())
            .isInstanceOf(IllegalStateException.class);
    }

    private static AgentLearningCandidate candidate() {
        AgentLearningCandidate candidate = new AgentLearningCandidate();
        candidate.setId(CANDIDATE_ID);
        candidate.setCandidateType(AgentLearningCandidateType.SKILL_PATCH.name());
        candidate.setStatus(AgentLearningCandidateStatus.CANARY.name());
        candidate.setGateVerdict(AgentLearningGateVerdict.PASSED.name());
        candidate.setFrozenCandidateRevisionId(REVISION_ID);
        candidate.setFrozenCandidateVersionRef("candidate:" + CANDIDATE_ID + ":v1");
        candidate.setFrozenCandidateHash("a".repeat(64));
        candidate.setEvidencePackageId(uuid("evidence-package"));
        candidate.setEvidencePackageHash("d".repeat(64));
        candidate.setEvidenceItemIdsJson("[\"" + uuid("evidence-item") + "\"]");
        candidate.setIntegrityStatus("VERIFIED_IMMUTABLE_EVIDENCE");
        candidate.setExcludedFromLearning(false);
        return candidate;
    }

    private static AgentLearningCandidateRevision revision(AgentLearningCandidate candidate)
        throws Exception {
        String artifact = MAPPER.writeValueAsString(Map.of(
            "candidateId", candidate.getId().toString(),
            "candidateType", AgentLearningCandidateType.SKILL_PATCH.name(),
            "patch", Map.of("targetSkillId", SKILL_ID.toString(), "markdown", SKILL_MD)));
        AgentLearningCandidateRevision revision = new AgentLearningCandidateRevision();
        revision.setId(REVISION_ID);
        revision.setCandidateId(candidate.getId());
        revision.setVersionRef(candidate.getFrozenCandidateVersionRef());
        revision.setCandidateHash(candidate.getFrozenCandidateHash());
        revision.setArtifactSnapshotJson(artifact);
        revision.setArtifactHash(AgentLearningEvaluationIntegrity.sha256(artifact));
        revision.setArtifactVerificationStatus(AgentLearningEvaluationIntegrity.VERIFIED);
        candidate.setFrozenArtifactHash(revision.getArtifactHash());
        return revision;
    }

    private static AgentLearningEvaluationRun evaluation(AgentLearningCandidate candidate) {
        AgentLearningEvaluationRun run = new AgentLearningEvaluationRun();
        run.setId(uuid("evaluation"));
        run.setCandidateId(candidate.getId());
        run.setStatus(AgentLearningEvaluationStatus.PASSED.name());
        run.setGateVerdict(AgentLearningGateVerdict.PASSED.name());
        run.setCandidateRevisionId(candidate.getFrozenCandidateRevisionId());
        run.setCandidateRevisionHash(candidate.getFrozenCandidateHash());
        run.setCandidateArtifactHash(candidate.getFrozenArtifactHash());
        run.setCandidateArtifactVerificationStatus(AgentLearningEvaluationIntegrity.VERIFIED);
        run.setEvaluationSetId(uuid("evaluation-set"));
        run.setEvaluationSetHash("c".repeat(64));
        run.setEvaluatorVersion("paired-evaluator-v7");
        run.setSampleSize(10);
        run.setScoreDelta(0.10d);
        run.setMinimumScoreDelta(0.03d);
        run.setConfidenceLowerBound(0.06d);
        run.setConfidenceConditionMet(true);
        run.setBaselineVersionRef("skill-version://" + BASELINE_VERSION_ID);
        return run;
    }

    private static CanaryPlan plan(AgentLearningCandidate candidate) {
        CanaryPlan plan = mock(CanaryPlan.class);
        when(plan.planId()).thenReturn(PLAN_ID);
        when(plan.planHash()).thenReturn("7".repeat(64));
        when(plan.scope()).thenReturn(new ImprovementScope("tenant-a", uuid("project")));
        when(plan.candidate()).thenReturn(new CandidateVersion(
            candidate.getId(), "candidate://" + candidate.getId(),
            candidate.getFrozenArtifactHash(), "owner"));
        return plan;
    }

    private static AssistantSkillInvocation invocation(
        UUID skillId,
        UUID versionId,
        String content,
        String validation
    ) {
        return new AssistantSkillInvocation(
            skillId.toString(), "skill", "description", content, null, "1",
            versionId.toString(), AgentLearningEvaluationIntegrity.sha256(content), validation,
            "database", List.of());
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void selectCandidate(CanaryService service) {
        when(service.execute(any(), any(Mono.class), any(Mono.class), anyString(), anyString(),
            any(ToIntFunction.class), any(Predicate.class))).thenAnswer(invocation ->
            invocation.getArgument(2));
    }

    private static void assertConflict(Mono<?> operation, String message) {
        assertThatThrownBy(operation::block)
            .isInstanceOf(ResponseStatusException.class);
    }

    private static final class FakeExecutionDatabase {
        private final AtomicReference<String> executionHash = new AtomicReference<>();
        private final Map<String, Object> execution = new LinkedHashMap<>();

        private void seed(
            UUID skillId,
            UUID baselineVersionId,
            UUID candidateVersionId,
            String artifactHash,
            CanaryPlan plan
        ) {
            execution.put("skillId", skillId);
            execution.put("baselineVersionId", baselineVersionId);
            execution.put("candidateVersionId", candidateVersionId);
            execution.put("candidateArtifactHash", artifactHash);
            Map<String, Object> proof = new LinkedHashMap<>();
            proof.put("planId", plan.planId());
            proof.put("planHash", plan.planHash());
            proof.put("candidateId", plan.candidate().candidateId());
            proof.put("skillId", skillId);
            proof.put("baselineVersionId", baselineVersionId);
            proof.put("candidateVersionId", candidateVersionId);
            proof.put("candidateArtifactHash", artifactHash);
            executionHash.set(AgentLearningEvaluationIntegrity.sha256(
                AgentLearningEvaluationIntegrity.canonicalJson(proof, MAPPER)));
        }

        private DatabaseClient database() {
            DatabaseClient database = mock(DatabaseClient.class);
            when(database.sql(anyString())).thenAnswer(invocation ->
                executeSpec(invocation.getArgument(0)));
            return database;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private DatabaseClient.GenericExecuteSpec executeSpec(String sql) {
            DatabaseClient.GenericExecuteSpec spec = mock(DatabaseClient.GenericExecuteSpec.class);
            Map<String, Object> bindings = new LinkedHashMap<>();
            when(spec.bind(anyString(), any())).thenAnswer(invocation -> {
                bindings.put(invocation.getArgument(0), invocation.getArgument(1));
                return spec;
            });
            when(spec.map(any(BiFunction.class))).thenAnswer(invocation -> {
                BiFunction<Row, RowMetadata, Object> mapper = invocation.getArgument(0);
                RowsFetchSpec rows = mock(RowsFetchSpec.class);
                when(rows.one()).thenReturn(Mono.defer(() -> {
                    if (sql.contains("append_agent_improvement_canary_skill_execution")) {
                        capture((String) bindings.get("json"));
                    }
                    return Mono.just(mapper.apply(row(sql), mock(RowMetadata.class)));
                }));
                return rows;
            });
            return spec;
        }

        private void capture(String json) {
            try {
                var root = MAPPER.readTree(json);
                execution.put("skillId", UUID.fromString(root.path("skillId").asText()));
                execution.put("baselineVersionId",
                    UUID.fromString(root.path("baselineVersionId").asText()));
                execution.put("candidateVersionId",
                    UUID.fromString(root.path("candidateVersionId").asText()));
                execution.put("candidateArtifactHash", root.path("candidateArtifactHash").asText());
                executionHash.set(root.path("executionHash").asText());
            } catch (Exception error) {
                throw new IllegalStateException(error);
            }
        }

        private Row row(String sql) {
            Row row = mock(Row.class);
            when(row.get(anyString(), any(Class.class))).thenAnswer(invocation -> {
                String column = invocation.getArgument(0);
                if ("stored_hash".equals(column)) return executionHash.get();
                if ("skill_id".equals(column)) return execution.get("skillId");
                if ("baseline_skill_version_id".equals(column)) {
                    return execution.get("baselineVersionId");
                }
                if ("candidate_skill_version_id".equals(column)) {
                    return execution.get("candidateVersionId");
                }
                if ("candidate_artifact_hash".equals(column)) {
                    return execution.get("candidateArtifactHash");
                }
                if ("execution_hash".equals(column)) return executionHash.get();
                return null;
            });
            return row;
        }
    }

    private static UUID uuid(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }
}
