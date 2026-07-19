package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantSkillInvocation;
import com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryRepository;
import com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryService;
import com.svedentsov.qa.skills.application.SkillRuntimeVersionSelector;
import com.svedentsov.qa.skills.application.SkillService;
import org.springframework.http.HttpStatus;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;

/** Материализует и выбирает точную версию навыка для проверяемого SKILL_PATCH. */
@Component
final class AgentLearningSkillCanaryExecutor implements SkillRuntimeVersionSelector {

    private final AgentLearningCandidateRepository candidateRepository;
    private final AgentLearningCandidateRevisionRepository revisionRepository;
    private final AgentLearningEvaluationRunRepository evaluationRepository;
    private final CanaryRepository canaryRepository;
    private final CanaryService canaryService;
    private final SkillService skillService;
    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;

    AgentLearningSkillCanaryExecutor(
            AgentLearningCandidateRepository candidateRepository,
            AgentLearningCandidateRevisionRepository revisionRepository,
            AgentLearningEvaluationRunRepository evaluationRepository,
            CanaryRepository canaryRepository,
            CanaryService canaryService,
            SkillService skillService,
            DatabaseClient databaseClient,
            ObjectMapper objectMapper
    ) {
        this.candidateRepository = Objects.requireNonNull(candidateRepository, "candidateRepository");
        this.revisionRepository = Objects.requireNonNull(revisionRepository, "revisionRepository");
        this.evaluationRepository = Objects.requireNonNull(evaluationRepository, "evaluationRepository");
        this.canaryRepository = Objects.requireNonNull(canaryRepository, "canaryRepository");
        this.canaryService = Objects.requireNonNull(canaryService, "canaryService");
        this.skillService = Objects.requireNonNull(skillService, "skillService");
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    Mono<PreparedSkillCanary> prepare(AgentLearningCandidate candidate) {
        AgentLearningCandidate value = Objects.requireNonNull(candidate, "candidate");
        if (!AgentLearningCandidateType.SKILL_PATCH.name().equals(value.getCandidateType())) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Проверяемый запуск пока поддерживает только SKILL_PATCH"));
        }
        if (value.getFrozenCandidateRevisionId() == null) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.CONFLICT, "У кандидата нет неизменяемой проверенной версии"));
        }
        return revisionRepository.findById(value.getFrozenCandidateRevisionId())
                .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.CONFLICT, "Неизменяемая версия кандидата не найдена")))
                .map(revision -> frozenArtifact(value, revision))
                .flatMap(artifact -> evaluationRepository
                        .findByCandidateIdOrderByCreatedAtDesc(value.getId())
                        .next()
                        .filter(run -> AgentLearningEvaluationIntegrity.isPositivePromotionProof(value, run))
                        .switchIfEmpty(Mono.error(new ResponseStatusException(
                                HttpStatus.CONFLICT, "Нет пригодного результата оценки для запуска")))
                        .map(run -> prepared(value, artifact, run)))
                .flatMap(prepared -> skillService.ensureCanaryVersion(
                                prepared.skillId(), prepared.candidateVersionId(),
                                prepared.baselineVersionId(), prepared.proposedSkillMd(),
                                value.getId(), value.getFrozenArtifactHash())
                        .flatMap(invocation -> verifyMaterialized(prepared, invocation)))
                ;
    }

    Mono<Void> bind(CanaryPlan plan, PreparedSkillCanary prepared) {
        CanaryPlan safePlan = Objects.requireNonNull(plan, "plan");
        PreparedSkillCanary safePrepared = Objects.requireNonNull(prepared, "prepared");
        Map<String, Object> proof = executionProof(safePlan, safePrepared);
        String executionHash = AgentLearningEvaluationIntegrity.sha256(
                AgentLearningEvaluationIntegrity.canonicalJson(proof, objectMapper));
        Map<String, Object> document = new LinkedHashMap<>(proof);
        document.put("executionHash", executionHash);
        String json = AgentLearningEvaluationIntegrity.canonicalJson(document, objectMapper);
        String documentHash = AgentLearningEvaluationIntegrity.sha256(json);
        return databaseClient.sql("""
                        SELECT stored_hash
                        FROM append_agent_improvement_canary_skill_execution(:json, :hash)
                        """)
                .bind("json", json)
                .bind("hash", documentHash)
                .map((row, metadata) -> row.get("stored_hash", String.class))
                .one()
                .filter(stored -> executionHash.equals(stored == null ? "" : stored.trim()))
                .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.CONFLICT, "Исполняемые версии пробного плана не сохранены")))
                .then();
    }

    @Override
    public Mono<AssistantSkillInvocation> select(SelectionRequest request) {
        SelectionRequest value = Objects.requireNonNull(request, "request");
        UUID skillId = parseUuid(value.defaultSkill().id());
        if (skillId == null) {
            return Mono.error(new IllegalArgumentException("Сохранённый навык не содержит корректный skillId"));
        }
        return activeExecutions(skillId)
                .take(2)
                .collectList()
                .flatMap(executions -> {
                    if (executions.isEmpty()) {
                        return Mono.empty();
                    }
                    if (executions.size() != 1) {
                        return Mono.error(new IllegalStateException(
                                "Для одного навыка найдено несколько действующих пробных планов"));
                    }
                    BoundSkillExecution execution = executions.getFirst();
                    CanaryPlan plan = execution.plan();
                    UUID exposureId = UUID.nameUUIDFromBytes((
                            "skill-canary-exposure:" + plan.planId() + ":" + value.runId() + ":" + skillId)
                            .getBytes(StandardCharsets.UTF_8));
                    String subjectHash = AgentLearningEvaluationIntegrity.sha256(
                            "skill-canary-subject:" + value.runId() + ":" + safe(value.agentId()));
                    ExposureCommand exposure = new ExposureCommand(
                            exposureId, plan.planId(), plan.scope(), subjectHash, Instant.now());
                    Mono<AssistantSkillInvocation> baseline = skillService
                            .resolveSkillInvocationById(skillId, execution.baselineVersionId());
                    Mono<AssistantSkillInvocation> candidate = skillService
                            .resolveSkillInvocationById(skillId, execution.candidateVersionId());
                    return canaryService.execute(
                            exposure,
                            baseline,
                            candidate,
                            "skill-version://" + execution.baselineVersionId(),
                            "skill-version://" + execution.candidateVersionId(),
                            this::qualityBasisPoints,
                            this::criticalIncident);
                });
    }

    private Flux<BoundSkillExecution> activeExecutions(UUID skillId) {
        return candidateRepository
                .findByStatusOrderByCreatedAtDesc(AgentLearningCandidateStatus.CANARY.name())
                .filter(candidate -> AgentLearningCandidateType.SKILL_PATCH.name()
                        .equals(candidate.getCandidateType()))
                .concatMap(candidate -> canaryRepository
                        .findActivePlansForCandidate(candidate.getId())
                        .concatMap(this::readExecution)
                        .filter(execution -> execution.skillId().equals(skillId)));
    }

    private Mono<BoundSkillExecution> readExecution(CanaryPlan plan) {
        return databaseClient.sql("""
                        SELECT skill_id, baseline_skill_version_id, candidate_skill_version_id,
                               candidate_artifact_hash, execution_hash
                        FROM agent_improvement_canary_skill_executions
                        WHERE plan_id = :planId AND plan_hash = :planHash
                        """)
                .bind("planId", plan.planId())
                .bind("planHash", plan.planHash())
                .map((row, metadata) -> new BoundSkillExecution(
                        plan,
                        row.get("skill_id", UUID.class),
                        row.get("baseline_skill_version_id", UUID.class),
                        row.get("candidate_skill_version_id", UUID.class),
                        trim(row.get("candidate_artifact_hash", String.class)),
                        trim(row.get("execution_hash", String.class))))
                .one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "У действующего пробного плана нет точных исполняемых версий")))
                .map(this::verifyExecution);
    }

    private FrozenSkillArtifact frozenArtifact(
            AgentLearningCandidate candidate,
            AgentLearningCandidateRevision revision
    ) {
        if (revision == null || !candidate.getId().equals(revision.getCandidateId())
                || !candidate.getFrozenCandidateRevisionId().equals(revision.getId())
                || !candidate.getFrozenCandidateHash().equals(revision.getCandidateHash())
                || !candidate.getFrozenArtifactHash().equals(revision.getArtifactHash())
                || !candidate.getFrozenCandidateVersionRef().equals(revision.getVersionRef())
                || !AgentLearningEvaluationIntegrity.VERIFIED
                        .equals(revision.getArtifactVerificationStatus())
                || !revision.getArtifactHash().equals(AgentLearningEvaluationIntegrity.sha256(
                        revision.getArtifactSnapshotJson()))) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Неизменяемая версия кандидата повреждена");
        }
        try {
            JsonNode root = objectMapper.readTree(revision.getArtifactSnapshotJson());
            JsonNode patch = root.path("patch");
            UUID skillId = firstUuid(patch, "skillId", "targetSkillId");
            String proposedSkillMd = firstText(
                    patch, "proposedSkillMd", "skillMd", "content", "markdown");
            if (!candidate.getId().toString().equals(root.path("candidateId").asText())
                    || !AgentLearningCandidateType.SKILL_PATCH.name()
                            .equals(root.path("candidateType").asText())
                    || skillId == null || proposedSkillMd == null || proposedSkillMd.isBlank()) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT, "Снимок SKILL_PATCH неполон");
            }
            return new FrozenSkillArtifact(skillId, proposedSkillMd);
        } catch (ResponseStatusException error) {
            throw error;
        } catch (Exception error) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Снимок SKILL_PATCH не читается", error);
        }
    }

    private PreparedSkillCanary prepared(
            AgentLearningCandidate candidate,
            FrozenSkillArtifact artifact,
            AgentLearningEvaluationRun run
    ) {
        UUID baselineVersionId = skillVersionId(run.getBaselineVersionRef());
        if (baselineVersionId == null) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Оценка SKILL_PATCH не содержит точную базовую версию навыка");
        }
        UUID candidateVersionId = UUID.nameUUIDFromBytes((
                "agent-learning-canary-skill:" + candidate.getId() + ":"
                        + candidate.getFrozenArtifactHash()).getBytes(StandardCharsets.UTF_8));
        return new PreparedSkillCanary(
                artifact.skillId(), baselineVersionId, candidateVersionId,
                artifact.proposedSkillMd());
    }

    private Mono<PreparedSkillCanary> verifyMaterialized(
            PreparedSkillCanary prepared,
            AssistantSkillInvocation invocation
    ) {
        if (!prepared.skillId().toString().equals(invocation.id())
                || !prepared.candidateVersionId().toString().equals(invocation.versionId())
                || !AgentLearningEvaluationIntegrity.sha256(prepared.proposedSkillMd())
                        .equals(invocation.contentHash())) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.CONFLICT, "Подготовленная версия навыка не совпадает с кандидатом"));
        }
        return Mono.just(prepared);
    }

    private int qualityBasisPoints(AssistantSkillInvocation invocation) {
        return "valid".equalsIgnoreCase(invocation.validationStatus()) ? 10_000 : 7_500;
    }

    private boolean criticalIncident(AssistantSkillInvocation invocation) {
        return invocation == null
                || invocation.skillMd() == null
                || invocation.skillMd().isBlank()
                || "invalid".equalsIgnoreCase(invocation.validationStatus());
    }

    private UUID skillVersionId(String value) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.startsWith("skill-version://")) {
            normalized = normalized.substring("skill-version://".length());
        } else if (normalized.startsWith("skillVersion:")) {
            normalized = normalized.substring("skillVersion:".length());
        }
        return parseUuid(normalized);
    }

    private Map<String, Object> executionProof(
            CanaryPlan plan,
            PreparedSkillCanary prepared
    ) {
        Map<String, Object> proof = new LinkedHashMap<>();
        proof.put("planId", plan.planId());
        proof.put("planHash", plan.planHash());
        proof.put("candidateId", plan.candidate().candidateId());
        proof.put("skillId", prepared.skillId());
        proof.put("baselineVersionId", prepared.baselineVersionId());
        proof.put("candidateVersionId", prepared.candidateVersionId());
        proof.put("candidateArtifactHash", plan.candidate().artifactHash());
        return proof;
    }

    private BoundSkillExecution verifyExecution(BoundSkillExecution execution) {
        CanaryPlan plan = execution.plan();
        PreparedSkillCanary prepared = new PreparedSkillCanary(
                execution.skillId(), execution.baselineVersionId(),
                execution.candidateVersionId(), "stored");
        String expected = AgentLearningEvaluationIntegrity.sha256(
                AgentLearningEvaluationIntegrity.canonicalJson(
                        executionProof(plan, prepared), objectMapper));
        if (execution.skillId() == null || execution.baselineVersionId() == null
                || execution.candidateVersionId() == null
                || execution.baselineVersionId().equals(execution.candidateVersionId())
                || !plan.candidate().artifactHash().equals(execution.candidateArtifactHash())
                || !expected.equals(execution.executionHash())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Привязка исполняемых версий пробного плана повреждена");
        }
        return execution;
    }

    private UUID firstUuid(JsonNode source, String... fields) {
        for (String field : fields) {
            UUID value = parseUuid(source.path(field).asText(null));
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String firstText(JsonNode source, String... fields) {
        for (String field : fields) {
            String value = source.path(field).asText(null);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private UUID parseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }

    record PreparedSkillCanary(
            UUID skillId,
            UUID baselineVersionId,
            UUID candidateVersionId,
            String proposedSkillMd
    ) {
    }

    private record FrozenSkillArtifact(UUID skillId, String proposedSkillMd) {
    }

    private record BoundSkillExecution(
            CanaryPlan plan,
            UUID skillId,
            UUID baselineVersionId,
            UUID candidateVersionId,
            String candidateArtifactHash,
            String executionHash
    ) {
    }
}
