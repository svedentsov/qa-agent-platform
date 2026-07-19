package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.memory.AgentExperienceMemoryService;
import com.svedentsov.qa.orchestration.memory.AgentExperienceRecord;
import com.svedentsov.qa.orchestration.memory.AgentExperienceRecordRepository;
import com.svedentsov.qa.orchestration.memory.ExperienceStatus;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyDtos.ArtifactDetails;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyDtos.DiffResponse;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningJourneyDtos.EventPage;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTask;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoard;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardService;
import com.svedentsov.qa.skills.application.SkillService;
import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.http.HttpStatus;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.RowsFetchSpec;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentLearningJourneyServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-14T08:00:00Z");

    private final AgentLearningCandidateService candidateService = mock(AgentLearningCandidateService.class);
    private final AgentLearningCandidateRepository candidateRepository = mock(AgentLearningCandidateRepository.class);
    private final AgentLearningCandidateEventRepository eventRepository = mock(AgentLearningCandidateEventRepository.class);
    private final AgentLearningEvaluationRunRepository evaluationRepository = mock(AgentLearningEvaluationRunRepository.class);
    private final AgentLearningPromotionService promotionService = mock(AgentLearningPromotionService.class);
    private final AgentExperienceMemoryService memoryService = mock(AgentExperienceMemoryService.class);
    private final AgentExperienceRecordRepository memoryRepository = mock(AgentExperienceRecordRepository.class);
    private final AgentTaskBoardService taskBoardService = mock(AgentTaskBoardService.class);
    private final SkillService skillService = mock(SkillService.class);
    private final LearningDatabase database = new LearningDatabase();
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    private AgentLearningJourneyService service;
    private AgentLearningCandidate skillCandidate;
    private AgentLearningCandidate memoryCandidate;
    private AgentLearningEvaluationRun evaluation;
    private List<AgentLearningCandidate> candidates;

    @BeforeEach
    void setUp() {
        skillCandidate = candidate(AgentLearningCandidateType.SKILL_PATCH.name(), "PROMOTED",
            "skillVersion:" + database.skillVersionId, "skillVersion:" + UUID.randomUUID());
        skillCandidate.setGateVerdict("NEEDS_REVIEW");
        memoryCandidate = candidate(AgentLearningCandidateType.MEMORY_ENTRY.name(), "ROLLED_BACK",
            "experience:" + database.experienceId, null);
        AgentLearningCandidate prompt = candidate(AgentLearningCandidateType.PROMPT_PATCH.name(), "REJECTED",
            "prompt:checkout", null);
        AgentLearningCandidate matrix = candidate(AgentLearningCandidateType.TEST_MATRIX_UPDATE.name(), "BLOCKED",
            "matrix:checkout", null);
        AgentLearningCandidate mode = candidate(AgentLearningCandidateType.MODE_POLICY_TUNING.name(), "CANARY",
            "mode:strict", "mode:previous");
        AgentLearningCandidate unknown = candidate("CUSTOM", "DRAFT", null, null);
        unknown.setRuntimeModeId(null);
        AgentLearningCandidate untyped = candidate(null, null, null, null);
        untyped.setSummary("Untyped candidate");
        candidates = List.of(skillCandidate, memoryCandidate, prompt, matrix, mode, unknown, untyped);

        evaluation = evaluation(skillCandidate);
        List<AgentLearningCandidateEvent> events = auditEvents(skillCandidate, evaluation);

        when(candidateService.list(any(AgentLearningCandidateQuery.class))).thenReturn(Flux.fromIterable(candidates));
        when(candidateService.get(skillCandidate.getId())).thenReturn(Mono.just(skillCandidate));
        when(candidateRepository.findAllByOrderByCreatedAtDesc()).thenReturn(Flux.fromIterable(candidates));
        when(evaluationRepository.findByCandidateIdOrderByCreatedAtDesc(any(UUID.class))).thenAnswer(invocation ->
            skillCandidate.getId().equals(invocation.getArgument(0)) ? Flux.just(evaluation) : Flux.empty());
        when(eventRepository.findByCandidateIdOrderByCreatedAtDesc(any(UUID.class))).thenAnswer(invocation ->
            skillCandidate.getId().equals(invocation.getArgument(0)) ? Flux.fromIterable(events) : Flux.empty());

        Map<String, Object> patch = new HashMap<>();
        patch.put("evidenceRefs", List.of("evidence:patch", "evidence:shared"));
        patch.put("proposedScope", Map.of("allowedRuntimeModes", List.of("STRICT", "AGENT")));
        patch.put("allowedRuntimeModes", "[\"SAFE\",\"STRICT\"]");
        patch.put("baselineSkillMd", "# Old\nold behavior");
        patch.put("proposedSkillMd", "# New\nnew behavior");
        patch.put("redactedPreview", "preview ".repeat(160));
        Map<String, Object> risk = new HashMap<>();
        risk.put("scopeExpansion", "true");
        risk.put("runtimeModeFingerprint", "fingerprint-1");
        risk.put("proposedScope", Map.of("allowedRuntimeModes", List.of("SAFE")));
        risk.put("allowedRuntimeModes", "MANUAL");
        when(candidateService.patch(any(AgentLearningCandidate.class))).thenReturn(patch);
        when(candidateService.risk(any(AgentLearningCandidate.class))).thenReturn(risk);

        AgentExperienceRecord memory = memoryRecord();
        when(memoryService.get(database.experienceId)).thenReturn(Mono.just(memory));

        AgentLearningCandidateEvent audit = new AgentLearningCandidateEvent();
        audit.setId(UUID.randomUUID());
        when(candidateService.audit(any(UUID.class), any(), anyString(), anyString(), any())).thenReturn(Mono.just(audit));
        when(memoryService.archive(any(UUID.class), anyString(), anyString())).thenReturn(Mono.just(memory));
        when(skillService.archive(any(UUID.class))).thenReturn(Mono.empty());
        when(promotionService.rollback(any(UUID.class), any(AgentLearningPromotionRequest.class))).thenReturn(Mono.just(
            new AgentLearningPromotionResult(skillCandidate.getId(), AgentLearningCandidateStatus.ROLLED_BACK,
                skillCandidate.getPromotedRef(), skillCandidate.getRollbackRef(), UUID.randomUUID(), NOW)
        ));

        AgentTaskBoard board = new AgentTaskBoard();
        board.setId(UUID.randomUUID());
        board.setName("Learning Journey follow-up");
        AgentTask task = new AgentTask();
        task.setId(UUID.randomUUID());
        task.setBoardId(board.getId());
        when(taskBoardService.listBoards(any(), any())).thenReturn(Flux.just(board), Flux.empty());
        when(taskBoardService.createBoard(any())).thenReturn(Mono.just(board));
        when(taskBoardService.enqueueTask(any())).thenReturn(Mono.just(task));

        service = new AgentLearningJourneyService(
            candidateService,
            candidateRepository,
            eventRepository,
            evaluationRepository,
            promotionService,
            memoryService,
            memoryRepository,
            taskBoardService,
            skillService,
            database.client,
            objectMapper
        );
    }

    @Test
    void combinesCandidateEvaluationAuditSkillAndMemoryUsageEvents() {
        EventPage page = service.events(null).block();

        assertThat(page).isNotNull();
        assertThat(page.items()).extracting(AgentLearningJourneyDtos.JourneyItem::eventType)
            .contains(
                "CANDIDATE_CREATED", "EVALUATION_COMPLETED", "ARTIFACT_PROMOTED", "CANARY_STARTED",
                "ARTIFACT_ROLLED_BACK", "CANDIDATE_REJECTED", "DRY_RUN_RECORDED", "FOLLOW_UP_CREATED",
                "ARTIFACT_ARCHIVED", "LEARNING_EVENT", "SKILL_LOADED", "MEMORY_RETRIEVED"
            );
        assertThat(page.items()).anySatisfy(item -> {
            if (item.candidateId() != null && item.candidateId().equals(skillCandidate.getId())) {
                assertThat(item.warnings()).contains("gate_requires_attention", "scope_expansion_requires_review");
                assertThat(item.actions()).contains("VIEW_DIFF", "ARCHIVE", "ROLLBACK");
                assertThat(item.evidenceRefs()).contains("evidence:patch");
            }
        });

        AgentLearningJourneyDtos.Diagnostics diagnostics = service.diagnostics().block();
        assertThat(diagnostics).isNotNull();
        assertThat(diagnostics.totalEvents()).isPositive();
        assertThat(diagnostics.runtimeUsageEvents()).isEqualTo(2);
        assertThat(diagnostics.warningEvents()).isPositive();
        assertThat(diagnostics.alerts()).isNotEmpty();
    }

    @Test
    void appliesCompleteQueryAndRejectsEachMismatchingFilter() {
        AgentLearningJourneyQuery matching = query(
            NOW.minusSeconds(100), NOW.plusSeconds(100), "AGENT", "SKILL_VERSION", "ACTIVE",
            "NEEDS_REVIEW", "planner", "skillVersion", "actor", true,
            skillCandidate.getProjectId().toString(), "workspace", true, "evidence:patch"
        );
        assertThat(service.events(matching).block().items()).isNotEmpty();

        List<AgentLearningJourneyQuery> mismatches = List.of(
            query(NOW.plusSeconds(1_000), null, null, null, null, null, null, null, null, null, null, null, null, null),
            query(null, NOW.minusSeconds(1_000), null, null, null, null, null, null, null, null, null, null, null, null),
            query(null, null, "MISSING", null, null, null, null, null, null, null, null, null, null, null),
            query(null, null, null, "MISSING", null, null, null, null, null, null, null, null, null, null),
            query(null, null, null, null, "MISSING", null, null, null, null, null, null, null, null, null),
            query(null, null, null, null, null, "MISSING", null, null, null, null, null, null, null, null),
            query(null, null, null, null, null, null, "missing-agent", null, null, null, null, null, null, null),
            query(null, null, null, null, null, null, null, "missing-target", null, null, null, null, null, null),
            query(null, null, null, null, null, null, null, null, "missing-actor", null, null, null, null, null),
            query(null, null, null, null, null, null, null, null, null, null, UUID.randomUUID().toString(), null, null, null),
            query(null, null, null, null, null, null, null, null, null, null, null, "missing-workspace", null, null),
            query(null, null, null, null, null, null, null, null, null, null, null, null, true, "missing-search")
        );
        mismatches.forEach(query -> assertThat(service.events(query).block().items()).isEmpty());
    }

    @Test
    void returnsCandidateMemoryAndSkillDetails() {
        ArtifactDetails candidate = service.details("candidate:" + skillCandidate.getId()).block();
        ArtifactDetails memory = service.details("experience:" + database.experienceId).block();
        ArtifactDetails skill = service.details("skillVersion:" + database.skillVersionId).block();

        assertThat(candidate.artifactType()).isEqualTo("SKILL_VERSION");
        assertThat(candidate.preview().content()).endsWith("...");
        assertThat(candidate.allowedRuntimeModes()).contains("STRICT", "SAFE", "MANUAL", "AGENT");
        assertThat(candidate.explanation()).isNotEmpty();
        assertThat(memory.artifactType()).isEqualTo("MEMORY_RECORD");
        assertThat(memory.usage().totalUses()).isEqualTo(2);
        assertThat(memory.warnings()).contains("artifact_not_active", "stale_usage");
        assertThat(skill.artifactType()).isEqualTo("SKILL_VERSION");
        assertThat(skill.usage().totalUses()).isEqualTo(3);

        assertStatus(HttpStatus.NOT_FOUND, () -> service.details("unknown:artifact").block());
    }

    @Test
    void buildsCandidateLibraryAndEmptyDiffs() {
        DiffResponse candidateDiff = service.diff("candidate:" + skillCandidate.getId()).block();
        DiffResponse libraryDiff = service.diff("skill:" + database.librarySkillId).block();
        DiffResponse emptyDiff = service.diff("unknown:artifact").block();

        assertThat(candidateDiff.diff()).contains("Old", "New");
        assertThat(libraryDiff.diff()).contains("Library skill");
        assertThat(emptyDiff.diff()).isEmpty();
        assertThat(emptyDiff.warnings()).isNotEmpty();
    }

    @Test
    void returnsLibraryAndMemoryDetailsWithoutSourceCandidate() {
        UUID standaloneExperienceId = UUID.randomUUID();
        AgentExperienceRecord standalone = memoryRecord();
        standalone.setId(standaloneExperienceId);
        standalone.setStatus(ExperienceStatus.ACTIVE.name());
        standalone.setExpiresAt(null);
        when(memoryService.get(standaloneExperienceId)).thenReturn(Mono.just(standalone));

        ArtifactDetails memory = service.details("experience:" + standaloneExperienceId).block();
        ArtifactDetails skill = service.details("skill:" + database.librarySkillId).block();

        assertThat(memory.source().candidateId()).isNull();
        assertThat(memory.explanation()).anyMatch(line -> line.contains("source candidate"));
        assertThat(skill.source().candidateId()).isNull();
        assertThat(skill.allowedRuntimeModes()).isEmpty();
    }

    @Test
    void archivesRollsBackAndCreatesFollowUpThroughExistingServices() {
        AgentLearningJourneyDtos.ActionRequest action =
            new AgentLearningJourneyDtos.ActionRequest(" operator ", " verified reason ", null);

        assertThat(service.archive("experience:" + database.experienceId, action).block().status())
            .isEqualTo(ExperienceStatus.ARCHIVED.name());
        assertThat(service.archive("skill:" + database.skillId, action).block().status()).isEqualTo("ARCHIVED");
        assertThat(service.archive("candidate:" + skillCandidate.getId(), action).block().status()).isEqualTo("ARCHIVED");
        assertThat(service.rollback("candidate:" + skillCandidate.getId(), action).block().status())
            .isEqualTo("ROLLED_BACK");

        AgentLearningJourneyDtos.ActionRequest followUp =
            new AgentLearningJourneyDtos.ActionRequest("operator", "inspect warning", "Review learning artifact");
        assertThat(service.followUp("candidate:" + skillCandidate.getId(), followUp).block().status()).isEqualTo("QUEUED");
        assertThat(service.followUp("unknown:artifact", followUp).block().status()).isEqualTo("QUEUED");
    }

    @Test
    void validatesArtifactAndActionInputsBeforeSideEffects() {
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.details(" "));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.diff(null));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.archive("candidate:x", null));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.archive("candidate:x",
            new AgentLearningJourneyDtos.ActionRequest("actor", " ", null)));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.followUp("candidate:x",
            new AgentLearningJourneyDtos.ActionRequest("actor", "reason", " ")));
        assertStatus(HttpStatus.NOT_FOUND, () -> service.archive("unknown:artifact",
            new AgentLearningJourneyDtos.ActionRequest(" actor ", " reason ", null)).block());
        assertStatus(HttpStatus.NOT_FOUND, () -> service.rollback("unknown:artifact",
            new AgentLearningJourneyDtos.ActionRequest("actor", "reason", null)).block());
    }

    private AgentLearningJourneyQuery query(
        Instant from,
        Instant to,
        String mode,
        String artifactType,
        String artifactStatus,
        String gate,
        String sourceAgent,
        String targetRef,
        String actor,
        Boolean warnings,
        String projectId,
        String workspaceId,
        Boolean rollback,
        String search
    ) {
        return new AgentLearningJourneyQuery(
            from, to, mode, artifactType, artifactStatus, gate, sourceAgent, targetRef, actor,
            warnings, projectId, workspaceId, rollback, search, 200, null
        );
    }

    private AgentLearningCandidate candidate(String type, String status, String promotedRef, String rollbackRef) {
        AgentLearningCandidate value = new AgentLearningCandidate();
        value.setId(UUID.randomUUID());
        value.setCandidateType(type);
        value.setStatus(status);
        value.setGateVerdict("PASSED");
        value.setTenantId("tenant-a");
        value.setProjectId(UUID.randomUUID());
        value.setWorkspaceId("workspace-a");
        value.setSessionId(UUID.randomUUID());
        value.setSourceProposalId(UUID.randomUUID());
        value.setSourceTrajectoryId(UUID.randomUUID());
        value.setSourceExecutionId(UUID.randomUUID());
        value.setSourceAgent("planner-agent");
        value.setTargetRef("target-" + value.getId());
        value.setRuntimeModeId("AGENT");
        value.setSummary("Candidate " + type);
        value.setRationale("A detailed rationale");
        value.setPromotedRef(promotedRef);
        value.setRollbackRef(rollbackRef);
        value.setCreatedAt(NOW.minusSeconds(20));
        value.setUpdatedAt(NOW.minusSeconds(10));
        value.setDecidedAt(NOW.minusSeconds(5));
        value.setDecidedBy("decision-actor");
        value.setDecisionReason("verified improvement");
        return value;
    }

    private AgentLearningEvaluationRun evaluation(AgentLearningCandidate candidate) {
        AgentLearningEvaluationRun value = new AgentLearningEvaluationRun();
        value.setId(UUID.randomUUID());
        value.setCandidateId(candidate.getId());
        value.setStatus("COMPLETED");
        value.setGateVerdict("PASSED");
        value.setCreatedAt(NOW.minusSeconds(9));
        value.setFinishedAt(NOW.minusSeconds(8));
        return value;
    }

    private List<AgentLearningCandidateEvent> auditEvents(
        AgentLearningCandidate candidate,
        AgentLearningEvaluationRun evaluation
    ) {
        List<String> types = new ArrayList<>(List.of(
            "candidate_created", "evaluation_completed", "candidate_promoted", "candidate_canary_started",
            "candidate_rolled_back", "candidate_rejected", "candidate_dry_run", "journey_follow_up_created",
            "journey_artifact_archived", "custom_event"
        ));
        types.add(null);
        List<AgentLearningCandidateEvent> result = new ArrayList<>();
        for (int index = 0; index < types.size(); index++) {
            AgentLearningCandidateEvent event = new AgentLearningCandidateEvent();
            event.setId(UUID.randomUUID());
            event.setCandidateId(candidate.getId());
            event.setEvaluationRunId(index % 2 == 0 ? evaluation.getId() : null);
            event.setEventType(types.get(index));
            event.setActor(index % 2 == 0 ? "audit-actor" : null);
            event.setDetailsJson(switch (index % 4) {
                case 0 -> "{\"summary\":\"audited event\",\"reason\":\"audit reason\",\"evidenceRefs\":[\"evidence:audit\"]}";
                case 1 -> "{}";
                case 2 -> "not-json";
                default -> null;
            });
            event.setCreatedAt(NOW.minusSeconds(7L - index));
            result.add(event);
        }
        return result;
    }

    private AgentExperienceRecord memoryRecord() {
        AgentExperienceRecord value = new AgentExperienceRecord();
        value.setId(database.experienceId);
        value.setType("LESSON");
        value.setStatus(ExperienceStatus.ARCHIVED.name());
        value.setTitle("Checkout lesson");
        value.setSummary("Stable retry behavior");
        value.setLesson("Keep the idempotency key stable");
        value.setScopeJson("{\"runtimeModes\":[\"AGENT\",\"SAFE\"],\"tenantId\":\"tenant-a\"}");
        value.setEvidenceJson("{\"sourceTrajectoryId\":\"" + UUID.randomUUID() + "\"}");
        value.setConfidenceOverall(0.92);
        value.setExpiresAt(Instant.EPOCH);
        return value;
    }

    private void assertStatus(HttpStatus status, org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action)
            .isInstanceOf(ResponseStatusException.class)
            .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode()).isEqualTo(status));
    }

    private static final class LearningDatabase {
        private final UUID skillId = UUID.randomUUID();
        private final UUID skillVersionId = UUID.randomUUID();
        private final UUID librarySkillId = UUID.randomUUID();
        private final UUID experienceId = UUID.randomUUID();
        private final DatabaseClient client = mock(DatabaseClient.class);

        private LearningDatabase() {
            when(client.sql(anyString())).thenAnswer(this::query);
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Object query(InvocationOnMock invocation) {
            String sql = invocation.getArgument(0, String.class);
            DatabaseClient.GenericExecuteSpec spec = mock(DatabaseClient.GenericExecuteSpec.class, RETURNS_SELF);
            when(spec.map(any(BiFunction.class))).thenAnswer(mapping -> mapped(sql, mapping.getArgument(0)));
            return spec;
        }

        private RowsFetchSpec<Object> mapped(String sql, BiFunction<Row, RowMetadata, Object> mapper) {
            List<Map<String, Object>> values = new ArrayList<>();
            if (sql.contains("FROM agent_skill_run_snapshots snap")) {
                values.add(map(
                    "id", UUID.randomUUID(), "run_id", UUID.randomUUID(), "custom_agent_id", "runtime-agent",
                    "skill_id", skillId, "skill_version_id", skillVersionId,
                    "applied_at", NOW.atOffset(ZoneOffset.UTC), "name", "Checkout skill", "status", "ACTIVE"
                ));
            } else if (sql.contains("FROM agent_experience_audit_events event")) {
                values.add(map(
                    "id", UUID.randomUUID(), "record_id", experienceId, "actor", "memory-runtime",
                    "details_json", Map.of("evidenceRefs", List.of("evidence:memory")),
                    "created_at", NOW.minusSeconds(1).atOffset(ZoneOffset.UTC),
                    "title", "Checkout lesson", "status", "ACTIVE"
                ));
            } else if (sql.contains("COUNT(*) AS total_uses") && sql.contains("agent_skill_run_snapshots")) {
                values.add(map("total_uses", 3L, "last_used_at", NOW.atOffset(ZoneOffset.UTC)));
            } else if (sql.contains("COUNT(*) AS total_uses") && sql.contains("agent_experience_audit_events")) {
                values.add(map("total_uses", 2L, "last_used_at", NOW.atOffset(ZoneOffset.UTC)));
            } else if (sql.contains("SELECT s.id AS skill_id")) {
                values.add(map(
                    "skill_id", skillId, "name", "Checkout skill", "description", "Safe checkout retries",
                    "status", "ACTIVE", "version_id", skillVersionId, "version_number", 7,
                    "validation_status", "VALID"
                ));
            } else if (sql.contains("skill_md")) {
                values.add(map("skill_md", "# Library skill\ncurrent behavior"));
            } else if (sql.contains("SELECT skill_id FROM skill_versions")) {
                values.add(map("skill_id", skillId));
            }

            List<Object> mapped = values.stream()
                .map(value -> mapper.apply(row(value), mock(RowMetadata.class)))
                .toList();
            RowsFetchSpec<Object> rows = mock(RowsFetchSpec.class);
            when(rows.all()).thenReturn(Flux.fromIterable(mapped));
            when(rows.one()).thenReturn(mapped.isEmpty() ? Mono.empty() : Mono.just(mapped.getFirst()));
            return rows;
        }

        private Row row(Map<String, Object> values) {
            Row row = mock(Row.class);
            when(row.get(anyString())).thenAnswer(invocation -> values.get(invocation.getArgument(0)));
            when(row.get(anyString(), any())).thenAnswer(invocation -> values.get(invocation.getArgument(0)));
            return row;
        }

        private Map<String, Object> map(Object... entries) {
            Map<String, Object> result = new HashMap<>();
            for (int index = 0; index < entries.length; index += 2) {
                result.put(String.valueOf(entries[index]), entries[index + 1]);
            }
            return result;
        }
    }
}
