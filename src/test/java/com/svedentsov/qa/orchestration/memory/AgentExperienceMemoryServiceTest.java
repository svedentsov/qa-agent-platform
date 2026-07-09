package com.svedentsov.qa.orchestration.memory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryRepository;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentExperienceMemoryServiceTest {

    @Mock
    private AgentExperienceRecordRepository recordRepository;
    @Mock
    private AgentExperienceAuditEventRepository auditRepository;
    @Mock
    private AgentExperienceFeedbackRepository feedbackRepository;
    @Mock
    private AgentRuntimeTrajectoryRepository trajectoryRepository;
    @Mock
    private AgentRuntimeTrajectoryService trajectoryService;
    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private R2dbcEntityTemplate entityTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private AgentExperienceMemoryProperties properties;
    private AgentExperienceMemoryService service;

    @BeforeEach
    void setUp() {
        properties = new AgentExperienceMemoryProperties();
        properties.setEnabled(true);
        properties.setRetrievalEnabled(true);
        properties.setExtractionEnabled(true);
        properties.setCuratorEnabled(true);
        properties.setActiveConfidenceThreshold(0.65d);
        service = new AgentExperienceMemoryService(
                recordRepository,
                auditRepository,
                feedbackRepository,
                trajectoryRepository,
                trajectoryService,
                new AgentExperienceSafetyChecker(),
                new AgentExperienceConfidenceScorer(),
                entityTemplate,
                properties,
                new AgentExperienceMemoryMetrics(),
                objectMapper
        );
        lenient().when(entityTemplate.insert(AgentExperienceAuditEvent.class).using(any(AgentExperienceAuditEvent.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        lenient().when(entityTemplate.insert(AgentExperienceRecord.class).using(any(AgentExperienceRecord.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        lenient().when(entityTemplate.insert(AgentExperienceFeedback.class).using(any(AgentExperienceFeedback.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
    }

    @Test
    void createDowngradesUnsafeActiveRecordToReviewRequired() {
        AgentExperienceCreateRequest request = createRequest(
                ExperienceStatus.ACTIVE,
                "Checkout retry lesson secret=abc",
                List.of("trajectory:checkout")
        );

        StepVerifier.create(service.create(request))
                .assertNext(record -> {
                    assertThat(record.getStatus()).isEqualTo(ExperienceStatus.REVIEW_REQUIRED.name());
                    assertThat(record.getTitle()).doesNotContain("secret=abc");
                    Map<String, Object> metadata = AgentExperienceJson.parseObject(record.getMetadataJson(), objectMapper);
                    assertThat(metadata.toString()).contains("sensitive_material_detected");
                })
                .verifyComplete();
    }

    @Test
    void activateRejectsRecordWithoutEvidenceRefs() {
        UUID recordId = UUID.randomUUID();
        AgentExperienceRecord record = activeRecord(recordId, "Checkout retry lesson", 0.80d, "qa-agent-platform", List.of());
        when(recordRepository.findById(recordId)).thenReturn(Mono.just(record));

        StepVerifier.create(service.activate(recordId, "reviewer", "review passed"))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResponseStatusException.class);
                    ResponseStatusException response = (ResponseStatusException) error;
                    assertThat(response.getStatusCode().value()).isEqualTo(422);
                    assertThat(response.getReason()).contains("evidence refs");
                })
                .verify();

        verify(recordRepository, never()).save(record);
    }

    @Test
    void retrieveReturnsScopedHighConfidenceMemoryWithCitations() {
        UUID selectedId = UUID.randomUUID();
        UUID lowConfidenceId = UUID.randomUUID();
        UUID otherProjectId = UUID.randomUUID();
        AgentExperienceRecord selected = activeRecord(
                selectedId,
                "Checkout retry lesson",
                0.82d,
                "qa-agent-platform",
                List.of("trajectory:checkout")
        );
        AgentExperienceRecord lowConfidence = activeRecord(
                lowConfidenceId,
                "Checkout retry draft",
                0.40d,
                "qa-agent-platform",
                List.of("trajectory:low")
        );
        AgentExperienceRecord otherProject = activeRecord(
                otherProjectId,
                "Checkout retry other project",
                0.90d,
                "billing-service",
                List.of("trajectory:billing")
        );
        when(recordRepository.findByStatusOrderByUpdatedAtDesc(eq(ExperienceStatus.ACTIVE.name())))
                .thenReturn(Flux.just(selected, lowConfidence, otherProject));

        AgentExperienceRetrieveRequest request = new AgentExperienceRetrieveRequest(
                null,
                null,
                "qa-agent-platform",
                "payments",
                null,
                "agent-default",
                "checkout retry evidence",
                5,
                0.65d,
                false
        );

        StepVerifier.create(service.retrieve(request))
                .assertNext(response -> {
                    assertThat(response.records()).hasSize(1);
                    AgentExperienceRetrievedRecord result = response.records().getFirst();
                    assertThat(result.recordId()).isEqualTo(selectedId);
                    assertThat(result.citations()).containsExactly("trajectory:checkout");
                    assertThat(result.reasons()).contains("query_overlap", "same_project", "same_domain", "same_runtime_mode");
                    assertThat(response.omitted()).anySatisfy(omitted -> {
                        assertThat(omitted).containsEntry("recordId", lowConfidenceId.toString());
                        assertThat(omitted).containsEntry("reason", "low_confidence");
                    });
                })
                .verifyComplete();
    }

    @Test
    void curatorFindsExpiredDuplicatesContradictionsAndSkillCandidates() {
        UUID expiredId = UUID.randomUUID();
        UUID canonicalId = UUID.randomUUID();
        UUID duplicateId = UUID.randomUUID();
        UUID successId = UUID.randomUUID();
        UUID contradictionId = UUID.randomUUID();
        UUID skillCandidateId = UUID.randomUUID();
        AgentExperienceRecord expired = activeRecord(
                expiredId,
                "Expired checkout retry lesson",
                0.81d,
                "qa-agent-platform",
                List.of("trajectory:expired")
        );
        expired.setExpiresAt(Instant.parse("2026-01-01T00:00:00Z"));
        AgentExperienceRecord canonical = activeRecord(
                canonicalId,
                "Checkout retry evidence workflow",
                0.90d,
                "qa-agent-platform-duplicates",
                List.of("trajectory:checkout-a")
        );
        AgentExperienceRecord duplicate = activeRecord(
                duplicateId,
                "Checkout retry evidence workflow",
                0.70d,
                "qa-agent-platform-duplicates",
                List.of("trajectory:checkout-b")
        );
        AgentExperienceRecord success = activeRecord(
                successId,
                "Checkout retry rollout pattern",
                0.88d,
                "qa-agent-platform",
                List.of("trajectory:shared")
        );
        success.setType(ExperienceType.SUCCESS_PATTERN.name());
        success.setLesson("Reuse checkout retry workflow when PSP telemetry verifies recovery.");
        AgentExperienceRecord contradiction = activeRecord(
                contradictionId,
                "Checkout retry rollout risk",
                0.74d,
                "qa-agent-platform",
                List.of("trajectory:shared")
        );
        contradiction.setType(ExperienceType.FAILURE_LESSON.name());
        contradiction.setLesson("Do not reuse checkout retry workflow without fresh PSP failure evidence.");
        AgentExperienceRecord skillCandidate = activeRecord(
                skillCandidateId,
                "Regression testing heuristic",
                0.86d,
                "qa-agent-platform",
                List.of("trajectory:heuristic")
        );
        skillCandidate.setType(ExperienceType.TESTING_HEURISTIC.name());
        skillCandidate.setLesson("Check each regression step, verify evidence, and reuse the workflow for similar tests.");
        when(recordRepository.findAllByOrderByUpdatedAtDesc())
                .thenReturn(Flux.just(expired, canonical, duplicate, success, contradiction, skillCandidate));
        when(recordRepository.save(any(AgentExperienceRecord.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.runCurator("curator"))
                .assertNext(result -> {
                    assertThat(result).containsEntry("markedStale", 1L);
                    assertThat(result).containsEntry("markedDuplicates", 1L);
                    assertThat(result).containsEntry("markedContradicted", 1L);
                    assertThat(result).containsEntry("skillPromotionCandidates", 1L);
                })
                .verifyComplete();

        assertThat(expired.getStatus()).isEqualTo(ExperienceStatus.STALE.name());
        assertThat(duplicate.getStatus()).isEqualTo(ExperienceStatus.STALE.name());
        assertThat(contradiction.getStatus()).isEqualTo(ExperienceStatus.CONTRADICTED.name());
        Map<String, Object> metadata = AgentExperienceJson.parseObject(skillCandidate.getMetadataJson(), objectMapper);
        assertThat(metadata.toString()).contains("skillPromotionCandidate=true");
        verify(entityTemplate.insert(AgentExperienceAuditEvent.class), atLeast(4)).using(any(AgentExperienceAuditEvent.class));
    }

    private AgentExperienceCreateRequest createRequest(
            ExperienceStatus status,
            String title,
            List<String> artifactRefs
    ) {
        return new AgentExperienceCreateRequest(
                ExperienceType.FAILURE_LESSON,
                status,
                title,
                "Retries need PSP outage evidence before rollout.",
                "Verify PSP retry coverage before promoting checkout regression changes.",
                List.of("checkout", "payment retry"),
                List.of("requires fresh PSP telemetry"),
                "tenant-1",
                "qa-agent-platform",
                "qa-agent-platform",
                "payments",
                List.of("root-cause-analyzer"),
                List.of("agent-default"),
                false,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                artifactRefs,
                List.of("src/test/java/CheckoutRetryTest.java"),
                List.of("Checkout retry suite"),
                "secret=abc",
                List.of("checkout", "retry"),
                Map.of("source", "unit-test"),
                Instant.parse("2026-07-03T08:00:00Z"),
                null
        );
    }

    private AgentExperienceRecord activeRecord(
            UUID id,
            String title,
            double confidence,
            String projectId,
            List<String> artifactRefs
    ) {
        AgentExperienceRecord record = new AgentExperienceRecord();
        record.setId(id);
        record.setType(ExperienceType.FAILURE_LESSON.name());
        record.setStatus(ExperienceStatus.ACTIVE.name());
        record.setTitle(title);
        record.setSummary("Retries need PSP outage evidence before rollout.");
        record.setLesson("Verify PSP retry coverage before promoting checkout regression changes.");
        record.setApplicabilityJson(AgentExperienceJson.toStringListJson(List.of("checkout", "payment retry"), objectMapper));
        record.setConstraintsJson(AgentExperienceJson.toStringListJson(List.of("requires fresh PSP telemetry"), objectMapper));
        record.setScopeJson(AgentExperienceJson.toObjectJson(Map.of(
                "projectId", projectId,
                "domain", "payments",
                "runtimeModes", List.of("agent-default")
        ), objectMapper));
        record.setEvidenceJson(AgentExperienceJson.toObjectJson(Map.of(
                "artifactRefs", artifactRefs,
                "sourceTrajectoryId", UUID.randomUUID().toString()
        ), objectMapper));
        record.setConfidenceJson(AgentExperienceJson.toObjectJson(Map.of("overall", confidence), objectMapper));
        record.setTagsJson(AgentExperienceJson.toStringListJson(List.of("checkout", "retry"), objectMapper));
        record.setMetadataJson(AgentExperienceJson.toObjectJson(Map.of(
                "safety", Map.of("safe", true)
        ), objectMapper));
        record.setTenantId("tenant-1");
        record.setProjectId(projectId);
        record.setRepository("qa-agent-platform");
        record.setDomain("payments");
        record.setGlobalScope(false);
        record.setConfidenceOverall(confidence);
        record.setCreatedAt(Instant.parse("2026-07-03T08:00:00Z"));
        record.setUpdatedAt(Instant.parse("2026-07-03T08:05:00Z"));
        return record;
    }
}
