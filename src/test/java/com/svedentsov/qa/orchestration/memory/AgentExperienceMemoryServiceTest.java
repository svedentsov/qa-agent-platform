package com.svedentsov.qa.orchestration.memory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidence;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidenceQueryPort;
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
import java.nio.charset.StandardCharsets;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
    private CompletedRunEvidenceQueryPort completedRunQuery;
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
        AtomicInteger idSequence = new AtomicInteger();
        OrchestrationIdSource idSource = namespace -> UUID.nameUUIDFromBytes(
                (namespace + ":" + idSequence.incrementAndGet()).getBytes(StandardCharsets.UTF_8));
        service = new AgentExperienceMemoryService(
                recordRepository,
                auditRepository,
                feedbackRepository,
                completedRunQuery,
                new AgentExperienceSafetyChecker(),
                new AgentExperienceConfidenceScorer(),
                entityTemplate,
                properties,
                new AgentExperienceMemoryMetrics(),
                objectMapper,
                () -> Instant.parse("2026-07-03T00:00:00Z"),
                idSource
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
                    assertThat(record.getId()).isEqualTo(UUID.nameUUIDFromBytes(
                            "experience-record:1".getBytes(StandardCharsets.UTF_8)));
                    assertThat(record.getCreatedAt()).isEqualTo(Instant.parse("2026-07-03T00:00:00Z"));
                    assertThat(record.getStatus()).isEqualTo(ExperienceStatus.REVIEW_REQUIRED.name());
                    assertThat(record.getTitle()).doesNotContain("secret=abc");
                    Map<String, Object> metadata = AgentExperienceJson.parseObject(record.getMetadataJson(), objectMapper);
                    assertThat(metadata.toString()).contains("sensitive_material_detected");
                })
                .verifyComplete();
    }

    @Test
    void diagnosticsListingAndLookupCoverEmptyCountsBothSourcesAndLookupErrors() {
        for (ExperienceStatus status : ExperienceStatus.values()) {
            when(recordRepository.countByStatus(status.name())).thenReturn(
                    status == ExperienceStatus.DRAFT ? Mono.empty() : Mono.just(2L));
        }
        when(recordRepository.count()).thenReturn(Mono.empty());

        StepVerifier.create(service.diagnostics())
                .assertNext(diagnostics -> {
                    assertThat(diagnostics.recordsByStatus()).containsEntry(ExperienceStatus.DRAFT.name(), 0L);
                    assertThat(diagnostics.recordsByStatus()).containsEntry(ExperienceStatus.ACTIVE.name(), 2L);
                    assertThat(diagnostics.totalRecords()).isZero();
                    assertThat(diagnostics.enabled()).isTrue();
                })
                .verifyComplete();

        AgentExperienceRecord first = activeRecord(
                UUID.randomUUID(), "first", 0.8d, "project", List.of("artifact:1"));
        AgentExperienceRecord second = activeRecord(
                UUID.randomUUID(), "second", 0.8d, "project", List.of("artifact:2"));
        when(recordRepository.findAllByOrderByUpdatedAtDesc()).thenReturn(Flux.just(first, second));
        when(recordRepository.findByStatusOrderByUpdatedAtDesc(ExperienceStatus.ACTIVE.name()))
                .thenReturn(Flux.just(second));
        StepVerifier.create(service.list(null, 0)).expectNext(first).verifyComplete();
        StepVerifier.create(service.list(ExperienceStatus.ACTIVE, 500)).expectNext(second).verifyComplete();

        StepVerifier.create(service.get(null))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("recordId is required"))
                .verify();
        UUID missing = UUID.randomUUID();
        when(recordRepository.findById(missing)).thenReturn(Mono.empty());
        StepVerifier.create(service.get(missing))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("Experience record not found"))
                .verify();
    }

    @Test
    void extractionCoversDisabledMissingSuccessfulAndFailureTrajectories() {
        UUID missing = UUID.randomUUID();
        properties.setExtractionEnabled(false);
        StepVerifier.create(service.extractFromTrajectory(missing))
                .expectError(ResponseStatusException.class).verify();
        StepVerifier.create(service.extractFromCompletedRun(completedRun(false, false)))
                .expectError(ResponseStatusException.class).verify();

        properties.setExtractionEnabled(true);
        StepVerifier.create(service.extractFromTrajectory(null))
                .expectError(ResponseStatusException.class).verify();
        StepVerifier.create(service.extractFromCompletedRun(null))
                .expectError(ResponseStatusException.class).verify();
        when(completedRunQuery.findById(missing)).thenReturn(Mono.empty());
        StepVerifier.create(service.extractFromTrajectory(missing))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("Trajectory not found"))
                .verify();

        CompletedRunEvidence success = completedRun(false, true);
        StepVerifier.create(service.extractFromCompletedRun(success))
                .assertNext(record -> {
                    assertThat(record.getType()).isEqualTo(ExperienceType.SUCCESS_PATTERN.name());
                    assertThat(record.getTitle()).contains("Success pattern");
                    assertThat(record.getCreatedAt()).isEqualTo(Instant.parse("2026-07-03T00:00:00Z"));
                })
                .verifyComplete();

        CompletedRunEvidence failure = completedRun(true, false);
        when(completedRunQuery.findById(failure.trajectoryId())).thenReturn(Mono.just(failure));
        StepVerifier.create(service.extractFromTrajectory(failure.trajectoryId()))
                .assertNext(record -> {
                    assertThat(record.getType()).isEqualTo(ExperienceType.FAILURE_LESSON.name());
                    assertThat(record.getStatus()).isEqualTo(ExperienceStatus.REVIEW_REQUIRED.name());
                    assertThat(record.getTitle()).contains("Failure lesson");
                })
                .verifyComplete();
    }

    @Test
    void activationAndFeedbackCoverConfidenceSafetySuccessAndRequiredArguments() {
        UUID lowId = UUID.randomUUID();
        AgentExperienceRecord low = activeRecord(lowId, "low", 0.10d, "project", List.of("artifact:1"));
        when(recordRepository.findById(lowId)).thenReturn(Mono.just(low));
        StepVerifier.create(service.activate(lowId, "reviewer", "reason"))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("Confidence"))
                .verify();

        UUID unsafeId = UUID.randomUUID();
        AgentExperienceRecord unsafe = activeRecord(
                unsafeId, "unsafe", 0.90d, "project", List.of("artifact:1"));
        unsafe.setMetadataJson(AgentExperienceJson.toObjectJson(
                Map.of("safety", Map.of("safe", false)), objectMapper));
        when(recordRepository.findById(unsafeId)).thenReturn(Mono.just(unsafe));
        StepVerifier.create(service.activate(unsafeId, "reviewer", "reason"))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("safety"))
                .verify();

        UUID validId = UUID.randomUUID();
        AgentExperienceRecord valid = activeRecord(
                validId, "valid", 0.90d, "project", List.of("artifact:1"));
        when(recordRepository.findById(validId)).thenReturn(Mono.just(valid));
        when(recordRepository.save(valid)).thenReturn(Mono.just(valid));
        StepVerifier.create(service.activate(validId, "reviewer", "approved"))
                .assertNext(record -> assertThat(record.getStatus()).isEqualTo(ExperienceStatus.ACTIVE.name()))
                .verifyComplete();

        StepVerifier.create(service.feedback(null, UUID.randomUUID(), ExperienceFeedbackRating.HELPFUL, "ok", "qa"))
                .expectError(ResponseStatusException.class).verify();
        StepVerifier.create(service.feedback(validId, UUID.randomUUID(), null, "ok", "qa"))
                .expectError(ResponseStatusException.class).verify();
        StepVerifier.create(service.feedback(
                        validId, UUID.randomUUID(), ExperienceFeedbackRating.HELPFUL,
                        " useful secret=abc ", " qa "))
                .assertNext(feedback -> {
                    assertThat(feedback.getRating()).isEqualTo(ExperienceFeedbackRating.HELPFUL.name());
                    assertThat(feedback.getComment()).doesNotContain("secret=abc");
                    assertThat(feedback.getActor()).isEqualTo("qa");
                })
                .verifyComplete();
    }

    @Test
    void remainingRetrievalValidationAndScopeShortCircuitsAreExplicitlyCovered() {
        properties.setRetrievalEnabled(false);
        StepVerifier.create(service.retrieve(null))
                .assertNext(response -> assertThat(response.omitted())
                        .containsExactly(Map.of("reason", "retrieval_disabled")))
                .verifyComplete();

        properties.setRetrievalEnabled(true);
        when(recordRepository.findByStatusOrderByUpdatedAtDesc(ExperienceStatus.ACTIVE.name()))
                .thenReturn(Flux.empty());
        StepVerifier.create(service.retrieve(null))
                .assertNext(response -> assertThat(response.records()).isEmpty())
                .verifyComplete();
        when(recordRepository.findAllByOrderByUpdatedAtDesc()).thenReturn(Flux.empty());
        StepVerifier.create(service.retrieve(new AgentExperienceRetrieveRequest(
                        null, null, null, null, null, null, "", 2, 0.1d, true)))
                .assertNext(response -> assertThat(response.records()).isEmpty())
                .verifyComplete();

        Mono<Void> nullUsage = invoke("recordRuntimeUsage",
                new Class<?>[]{AgentExperienceRetrieveResponse.class, AgentExperienceRetrieveRequest.class},
                null, null);
        StepVerifier.create(nullUsage).verifyComplete();
        Mono<Void> emptyUsage = invoke("recordRuntimeUsage",
                new Class<?>[]{AgentExperienceRetrieveResponse.class, AgentExperienceRetrieveRequest.class},
                new AgentExperienceRetrieveResponse(List.of(), 0, List.of()), null);
        StepVerifier.create(emptyUsage).verifyComplete();
        AgentExperienceRetrievedRecord retrieved = new AgentExperienceRetrievedRecord(
                UUID.randomUUID(), "title", "summary", "lesson", 0.9d, 0.5d,
                List.of("artifact:1"), List.of("query_overlap"));
        Mono<Void> defaultRequestUsage = invoke("recordRuntimeUsage",
                new Class<?>[]{AgentExperienceRetrieveResponse.class, AgentExperienceRetrieveRequest.class},
                new AgentExperienceRetrieveResponse(List.of(retrieved), 10, List.of()), null);
        StepVerifier.create(defaultRequestUsage).verifyComplete();

        AgentExperienceRecord left = activeRecord(
                UUID.randomUUID(), "left", 0.8d, "project", List.of("artifact:1"));
        AgentExperienceRecord right = activeRecord(
                UUID.randomUUID(), "right", 0.8d, "project", List.of("artifact:2"));
        left.setRepository(null);
        right.setRepository(null);
        left.setDomain(null);
        right.setDomain(null);
        left.setProjectId("project-a");
        right.setProjectId(null);
        assertThat(sameScope(left, right)).isFalse();
        left.setProjectId(null);
        left.setRepository("repo-a");
        right.setRepository(null);
        assertThat(sameScope(left, right)).isFalse();
        right.setRepository("REPO-A");
        assertThat(sameScope(left, right)).isTrue();
        left.setRepository(null);
        right.setRepository(null);
        left.setDomain("domain-a");
        right.setDomain(null);
        assertThat(sameScope(left, right)).isFalse();

        AgentExperienceRetrieveRequest missingRequestScope = new AgentExperienceRetrieveRequest(
                null, null, null, null, null, null, "", 1, 0.1d, false);
        left.setTenantId("tenant-a");
        left.setProjectId("project-a");
        assertThat(scopeMatches(left, missingRequestScope)).isFalse();
        left.setTenantId(null);
        AgentExperienceRetrieveRequest missingProjectScope = new AgentExperienceRetrieveRequest(
                null, "tenant-a", null, null, null, null, "", 1, 0.1d, false);
        assertThat(scopeMatches(left, missingProjectScope)).isFalse();

        AgentExperienceRetrieveRequest mismatchingScore = new AgentExperienceRetrieveRequest(
                null, null, "other-project", "other-domain", null, "other-mode",
                "zzzz", 1, 0.1d, false);
        Object scored = invoke("score",
                new Class<?>[]{AgentExperienceRecord.class, AgentExperienceRetrieveRequest.class},
                left, mismatchingScore);
        assertThat((Double) accessor(scored, "relevance")).isEqualTo(0.10d);
        assertThat((List<?>) accessor(scored, "reasons")).isEmpty();

        AgentExperienceCreateRequest nullEvidence = request(
                ExperienceType.PROJECT_FACT, ExperienceStatus.DRAFT,
                "title", "summary", "lesson", false);
        Map<String, Object> evidence = invoke(
                "evidence", new Class<?>[]{AgentExperienceCreateRequest.class}, nullEvidence);
        assertThat(evidence).containsEntry("sourceTrajectoryId", "")
                .containsEntry("sourceTaskId", "")
                .containsEntry("sourceSessionId", "")
                .containsEntry("observedAt", Instant.parse("2026-07-03T00:00:00Z").toString());

        properties.setReviewRequiredForGlobal(false);
        AgentExperienceCreateRequest globalActive = request(
                ExperienceType.PROJECT_FACT, ExperienceStatus.ACTIVE,
                "title", "summary", "lesson", true);
        assertThat((AgentExperienceCreateRequest) invoke(
                "validate", new Class<?>[]{AgentExperienceCreateRequest.class}, globalActive))
                .isSameAs(globalActive);
        AgentExperienceSafetyChecker.SafetyResult safe = new AgentExperienceSafetyChecker.SafetyResult(true, null, null);
        assertThat(effectiveStatus(globalActive, safe, confidence(0.9d))).isEqualTo(ExperienceStatus.ACTIVE);
        properties.setReviewRequiredForGlobal(true);
        AgentExperienceCreateRequest globalDraft = request(
                ExperienceType.PROJECT_FACT, ExperienceStatus.DRAFT,
                "title", "summary", "lesson", true);
        assertThat((AgentExperienceCreateRequest) invoke(
                "validate", new Class<?>[]{AgentExperienceCreateRequest.class}, globalDraft))
                .isSameAs(globalDraft);
        assertThat(effectiveStatus(request(ExperienceType.PROJECT_FACT, ExperienceStatus.DRAFT,
                "title", "summary", "lesson", false), safe, confidence(0.1d)))
                .isEqualTo(ExperienceStatus.DRAFT);
    }

    @Test
    void activationDistinguishesMalformedEvidenceFromAbsentSafetyMetadata() {
        UUID malformedId = UUID.randomUUID();
        AgentExperienceRecord malformed = activeRecord(
                malformedId, "malformed", 0.9d, "project", List.of("artifact:1"));
        malformed.setEvidenceJson(AgentExperienceJson.toObjectJson(
                Map.of("artifactRefs", "artifact:1"), objectMapper));
        when(recordRepository.findById(malformedId)).thenReturn(Mono.just(malformed));
        StepVerifier.create(service.activate(malformedId, "reviewer", "reason"))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("evidence refs"))
                .verify();

        UUID noSafetyId = UUID.randomUUID();
        AgentExperienceRecord noSafety = activeRecord(
                noSafetyId, "safe by absence", 0.9d, "project", List.of("artifact:1"));
        noSafety.setMetadataJson("{}");
        when(recordRepository.findById(noSafetyId)).thenReturn(Mono.just(noSafety));
        when(recordRepository.save(noSafety)).thenReturn(Mono.just(noSafety));
        StepVerifier.create(service.activate(noSafetyId, "reviewer", "approved"))
                .assertNext(record -> assertThat(record.getStatus()).isEqualTo(ExperienceStatus.ACTIVE.name()))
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
                "tenant-1",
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
    void scopedRetrievalFailsClosedForMissingOrMismatchedTenantProjectAgentAndMode() {
        AgentExperienceRecord record = activeRecord(
                UUID.randomUUID(),
                "Scoped checkout retry lesson",
                0.90d,
                "qa-agent-platform",
                List.of("trajectory:scoped")
        );
        record.setScopeJson(AgentExperienceJson.toObjectJson(Map.of(
                "tenantId", "tenant-1",
                "projectId", "qa-agent-platform",
                "domain", "payments",
                "agentIds", List.of("test-case-generator"),
                "runtimeModes", List.of("agent-default"),
                "global", false
        ), objectMapper));

        AgentExperienceRetrieveRequest matching = new AgentExperienceRetrieveRequest(
                null, "tenant-1", "qa-agent-platform", "payments",
                "TEST-CASE-GENERATOR", "AGENT_DEFAULT",
                "checkout retry evidence", 5, 0.65d, false);
        assertThat(scopeMatches(record, matching)).isTrue();

        assertThat(scopeMatches(record, new AgentExperienceRetrieveRequest(
                null, null, "qa-agent-platform", "payments",
                "test-case-generator", "agent-default", "", 5, 0.65d, false))).isFalse();
        assertThat(scopeMatches(record, new AgentExperienceRetrieveRequest(
                null, "tenant-2", "qa-agent-platform", "payments",
                "test-case-generator", "agent-default", "", 5, 0.65d, false))).isFalse();
        assertThat(scopeMatches(record, new AgentExperienceRetrieveRequest(
                null, "tenant-1", null, "payments",
                "test-case-generator", "agent-default", "", 5, 0.65d, false))).isFalse();
        assertThat(scopeMatches(record, new AgentExperienceRetrieveRequest(
                null, "tenant-1", "billing-service", "payments",
                "test-case-generator", "agent-default", "", 5, 0.65d, false))).isFalse();
        assertThat(scopeMatches(record, new AgentExperienceRetrieveRequest(
                null, "tenant-1", "qa-agent-platform", "payments",
                null, "agent-default", "", 5, 0.65d, false))).isFalse();
        assertThat(scopeMatches(record, new AgentExperienceRetrieveRequest(
                null, "tenant-1", "qa-agent-platform", "payments",
                "root-cause-analyzer", "agent-default", "", 5, 0.65d, false))).isFalse();
        assertThat(scopeMatches(record, new AgentExperienceRetrieveRequest(
                null, "tenant-1", "qa-agent-platform", "payments",
                "test-case-generator", null, "", 5, 0.65d, false))).isFalse();
        assertThat(scopeMatches(record, new AgentExperienceRetrieveRequest(
                null, "tenant-1", "qa-agent-platform", "payments",
                "test-case-generator", "chat-default", "", 5, 0.65d, false))).isFalse();
        assertThat(scopeMatches(record, null)).isFalse();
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

    @Test
    void curatorPrimitiveRulesCoverStatusesScopesDuplicatesAndContradictions() {
        AgentExperienceRecord left = activeRecord(UUID.randomUUID(), "shared checkout workflow", 0.80d,
                "project-a", List.of("artifact:shared"));
        AgentExperienceRecord right = activeRecord(UUID.randomUUID(), "shared checkout workflow", 0.70d,
                "project-a", List.of("artifact:shared"));

        for (ExperienceStatus terminal : List.of(
                ExperienceStatus.ARCHIVED,
                ExperienceStatus.REJECTED,
                ExperienceStatus.STALE,
                ExperienceStatus.CONTRADICTED
        )) {
            left.setStatus(terminal.name());
            assertThat(bool("terminalStatus", new Class<?>[]{AgentExperienceRecord.class}, left)).isTrue();
        }
        left.setStatus(null);
        assertThat(bool("terminalStatus", new Class<?>[]{AgentExperienceRecord.class}, left)).isFalse();
        left.setStatus(ExperienceStatus.ACTIVE.name());

        assertThat(sameScope(left, right)).isTrue();
        right.setProjectId("project-b");
        assertThat(sameScope(left, right)).isFalse();
        left.setProjectId(null);
        right.setProjectId(null);
        left.setRepository("repo-a");
        right.setRepository("repo-b");
        assertThat(sameScope(left, right)).isFalse();
        left.setRepository(null);
        right.setRepository(null);
        left.setDomain("domain-a");
        right.setDomain("domain-b");
        assertThat(sameScope(left, right)).isFalse();
        right.setDomain("DOMAIN-A");
        assertThat(sameScope(left, right)).isTrue();
        left.setDomain(null);
        right.setDomain(null);
        assertThat(sameScope(left, right)).isFalse();
        left.setGlobalScope(true);
        assertThat(sameScope(left, right)).isTrue();
        left.setGlobalScope(false);
        right.setGlobalScope(true);
        assertThat(sameScope(left, right)).isTrue();
        right.setGlobalScope(false);

        left.setType(ExperienceType.SUCCESS_PATTERN.name());
        right.setType(ExperienceType.SUCCESS_PATTERN.name());
        assertThat(duplicates(left, right, 0.71d, false)).isFalse();
        assertThat(duplicates(left, right, 0.72d, false)).isTrue();
        assertThat(duplicates(left, right, 0.55d, true)).isTrue();
        assertThat(duplicates(left, right, 0.54d, true)).isFalse();
        right.setType(ExperienceType.FAILURE_LESSON.name());
        assertThat(duplicates(left, right, 1.0d, true)).isFalse();

        assertThat(incompatible(left, right)).isTrue();
        right.setType(ExperienceType.RISK_OBSERVATION.name());
        assertThat(incompatible(left, right)).isTrue();
        left.setType(ExperienceType.FAILURE_LESSON.name());
        right.setType(ExperienceType.SUCCESS_PATTERN.name());
        assertThat(incompatible(left, right)).isTrue();
        left.setType(ExperienceType.RISK_OBSERVATION.name());
        assertThat(incompatible(left, right)).isTrue();
        right.setType(ExperienceType.TESTING_HEURISTIC.name());
        assertThat(incompatible(left, right)).isFalse();
        assertThat(contradicts(left, right, 1.0d, true)).isFalse();
        left.setType(ExperienceType.SUCCESS_PATTERN.name());
        right.setType(ExperienceType.FAILURE_LESSON.name());
        assertThat(contradicts(left, right, 0.41d, false)).isFalse();
        assertThat(contradicts(left, right, 0.42d, false)).isTrue();
        assertThat(contradicts(left, right, 0.0d, true)).isTrue();
    }

    @Test
    void promotionSimilarityAndStrengthRulesCoverEveryFallbackAndTieBreak() {
        AgentExperienceRecord record = activeRecord(UUID.randomUUID(), "plain memory", 0.90d,
                "project", List.of("artifact:1", "artifact:2"));
        record.setType(ExperienceType.SUCCESS_PATTERN.name());
        record.setSummary("plain observation");
        record.setLesson("plain observation only");
        record.setApplicabilityJson("[]");
        record.setTagsJson("[]");

        record.setStatus(ExperienceStatus.DRAFT.name());
        assertThat(skillCandidate(record)).isFalse();
        record.setStatus(ExperienceStatus.ACTIVE.name());
        record.setConfidenceOverall(0.10d);
        assertThat(skillCandidate(record)).isFalse();
        record.setConfidenceOverall(0.90d);
        record.setMetadataJson(AgentExperienceJson.toObjectJson(Map.of(
                "curator", Map.of("skillPromotionCandidate", true)), objectMapper));
        assertThat(skillCandidate(record)).isFalse();
        record.setMetadataJson("{}");
        record.setType(ExperienceType.PROJECT_FACT.name());
        assertThat(skillCandidate(record)).isFalse();
        record.setType(ExperienceType.SUCCESS_PATTERN.name());
        assertThat(skillCandidate(record)).isFalse();
        record.setLesson("verify each step in reusable workflow");
        assertThat(skillCandidate(record)).isTrue();
        record.setType(ExperienceType.TESTING_HEURISTIC.name());
        assertThat(skillCandidate(record)).isTrue();
        record.setType(ExperienceType.DEBUGGING_CLUE.name());
        assertThat(skillCandidate(record)).isTrue();

        AgentExperienceRecord empty = activeRecord(UUID.randomUUID(), "", 0.50d, "project", List.of());
        empty.setTitle("");
        empty.setSummary("");
        empty.setLesson("");
        empty.setApplicabilityJson("");
        empty.setTagsJson("");
        assertThat(similarity(empty, record)).isZero();
        AgentExperienceRecord identical = activeRecord(UUID.randomUUID(), record.getTitle(), 0.50d,
                "project", List.of());
        identical.setSummary(record.getSummary());
        identical.setLesson(record.getLesson());
        identical.setApplicabilityJson(record.getApplicabilityJson());
        identical.setTagsJson(record.getTagsJson());
        assertThat(similarity(record, identical)).isEqualTo(1.0d);
        identical.setLesson("different unique token");
        assertThat(similarity(record, identical)).isBetween(0.0d, 1.0d);

        AgentExperienceRecord older = activeRecord(UUID.randomUUID(), "older", 0.70d, "project", List.of());
        AgentExperienceRecord newer = activeRecord(UUID.randomUUID(), "newer", 0.70d, "project", List.of());
        older.setUpdatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        newer.setUpdatedAt(Instant.parse("2026-01-02T00:00:00Z"));
        assertThat(weaker(older, newer)).isSameAs(older);
        assertThat(stronger(older, newer)).isSameAs(newer);
        older.setUpdatedAt(null);
        newer.setUpdatedAt(null);
        assertThat(weaker(older, newer)).isSameAs(newer);
        older.setConfidenceOverall(0.60d);
        assertThat(weaker(older, newer)).isSameAs(older);
        assertThat(stronger(older, newer)).isSameAs(newer);

        assertThat(this.<List<String>>invoke("artifactRefs", new Class<?>[]{AgentExperienceRecord.class}, record))
                .containsExactly("artifact:1", "artifact:2");
        record.setEvidenceJson("{}");
        assertThat(this.<List<String>>invoke("artifactRefs", new Class<?>[]{AgentExperienceRecord.class}, record))
                .isEmpty();
    }

    @Test
    void scoringScopeAndRetrievalCoverGlobalMismatchesLowRelevanceAndAllReasons() {
        AgentExperienceRecord record = activeRecord(UUID.randomUUID(), "checkout retry workflow", 0.90d,
                "project-a", List.of("artifact:1"));
        AgentExperienceRetrieveRequest matching = new AgentExperienceRetrieveRequest(
                null, "tenant-1", "project-a", "payments", null, "agent-default",
                "checkout retry workflow evidence", 5, 0.65d, false);

        assertThat(scopeMatches(null, matching)).isFalse();
        record.setGlobalScope(true);
        record.setTenantId("other");
        assertThat(scopeMatches(record, matching)).isTrue();
        record.setGlobalScope(false);
        assertThat(scopeMatches(record, matching)).isFalse();
        record.setTenantId("tenant-1");
        record.setProjectId("other");
        assertThat(scopeMatches(record, matching)).isFalse();
        record.setProjectId("project-a");
        assertThat(scopeMatches(record, matching)).isTrue();

        Object scored = invoke("score", new Class<?>[]{AgentExperienceRecord.class, AgentExperienceRetrieveRequest.class},
                record, matching);
        assertThat((Double) accessor(scored, "relevance")).isGreaterThan(0.50d);
        assertThat(this.<List<String>>cast(accessor(scored, "reasons")))
                .contains("query_overlap", "same_domain", "same_project", "same_runtime_mode");

        AgentExperienceRetrieveRequest blank = new AgentExperienceRetrieveRequest(
                null, null, null, null, null, null, "", null, null, false);
        Object minimallyScored = invoke("score",
                new Class<?>[]{AgentExperienceRecord.class, AgentExperienceRetrieveRequest.class}, record, blank);
        assertThat((Double) accessor(minimallyScored, "relevance")).isEqualTo(0.10d);
        assertThat((List<?>) accessor(minimallyScored, "reasons")).isEmpty();

        AgentExperienceRecord lowConfidence = activeRecord(UUID.randomUUID(), "checkout retry", 0.20d,
                "project-a", List.of("artifact:low"));
        AgentExperienceRecord irrelevant = activeRecord(UUID.randomUUID(), "unrelated", 0.90d,
                "project-a", List.of("artifact:other"));
        irrelevant.setTenantId("tenant-1");
        AgentExperienceRetrieveResponse response = invoke(
                "retrieveFrom",
                new Class<?>[]{List.class, AgentExperienceRetrieveRequest.class, int.class, double.class},
                List.of(record, lowConfidence, irrelevant), matching, 1, 0.65d);
        assertThat(response.records()).hasSize(1);
        assertThat(response.omitted()).extracting(value -> value.get("recordId"))
                .contains(lowConfidence.getId().toString());
        assertThat(response.tokenEstimate()).isPositive();
    }

    @Test
    void validationStatusAndScalarHelpersCoverNullGlobalLowConfidenceAndDefaults() {
        assertThatThrownBy(() -> invoke("validate", new Class<?>[]{AgentExperienceCreateRequest.class}, (Object) null))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> invoke("validate", new Class<?>[]{AgentExperienceCreateRequest.class},
                request(null, ExperienceStatus.DRAFT, "title", "summary", "lesson", false)))
                .isInstanceOf(ResponseStatusException.class);
        for (AgentExperienceCreateRequest invalid : List.of(
                request(ExperienceType.PROJECT_FACT, ExperienceStatus.DRAFT, "", "summary", "lesson", false),
                request(ExperienceType.PROJECT_FACT, ExperienceStatus.DRAFT, "title", "", "lesson", false),
                request(ExperienceType.PROJECT_FACT, ExperienceStatus.DRAFT, "title", "summary", "", false)
        )) {
            assertThatThrownBy(() -> invoke("validate", new Class<?>[]{AgentExperienceCreateRequest.class}, invalid))
                    .isInstanceOf(ResponseStatusException.class);
        }
        assertThatThrownBy(() -> invoke("validate", new Class<?>[]{AgentExperienceCreateRequest.class},
                request(ExperienceType.PROJECT_FACT, ExperienceStatus.ACTIVE, "title", "summary", "lesson", true)))
                .isInstanceOf(ResponseStatusException.class);
        AgentExperienceCreateRequest valid = request(
                ExperienceType.PROJECT_FACT, ExperienceStatus.ACTIVE, "title", "summary", "lesson", false);
        assertThat((AgentExperienceCreateRequest) invoke("validate",
                new Class<?>[]{AgentExperienceCreateRequest.class}, valid)).isSameAs(valid);

        AgentExperienceSafetyChecker.SafetyResult safe = new AgentExperienceSafetyChecker.SafetyResult(true, null, null);
        AgentExperienceSafetyChecker.SafetyResult unsafe = new AgentExperienceSafetyChecker.SafetyResult(false, null, null);
        AgentExperienceConfidenceScorer.Confidence high = confidence(0.90d);
        AgentExperienceConfidenceScorer.Confidence low = confidence(0.10d);
        assertThat(effectiveStatus(valid, unsafe, high)).isEqualTo(ExperienceStatus.REVIEW_REQUIRED);
        assertThat(effectiveStatus(request(ExperienceType.PROJECT_FACT, ExperienceStatus.ACTIVE,
                "title", "summary", "lesson", true), safe, high)).isEqualTo(ExperienceStatus.REVIEW_REQUIRED);
        assertThat(effectiveStatus(valid, safe, low)).isEqualTo(ExperienceStatus.REVIEW_REQUIRED);
        assertThat(effectiveStatus(request(ExperienceType.PROJECT_FACT, null,
                "title", "summary", "lesson", false), safe, high)).isEqualTo(ExperienceStatus.DRAFT);
        assertThat(effectiveStatus(valid, safe, high)).isEqualTo(ExperienceStatus.ACTIVE);

        AgentExperienceRecord record = new AgentExperienceRecord();
        record.setType(null);
        record.setStatus(null);
        assertThat((ExperienceType) invoke("type", new Class<?>[]{AgentExperienceRecord.class}, record))
                .isEqualTo(ExperienceType.PROJECT_FACT);
        assertThat((ExperienceStatus) invoke("status", new Class<?>[]{AgentExperienceRecord.class}, record))
                .isEqualTo(ExperienceStatus.DRAFT);
        record.setType("BAD");
        record.setStatus("BAD");
        assertThat((ExperienceType) invoke("type", new Class<?>[]{AgentExperienceRecord.class}, record))
                .isEqualTo(ExperienceType.PROJECT_FACT);
        assertThat((ExperienceStatus) invoke("status", new Class<?>[]{AgentExperienceRecord.class}, record))
                .isEqualTo(ExperienceStatus.DRAFT);
        record.setType(ExperienceType.DEBUGGING_CLUE.name());
        record.setStatus(ExperienceStatus.ACTIVE.name());
        assertThat((ExperienceType) invoke("type", new Class<?>[]{AgentExperienceRecord.class}, record))
                .isEqualTo(ExperienceType.DEBUGGING_CLUE);
        assertThat((ExperienceStatus) invoke("status", new Class<?>[]{AgentExperienceRecord.class}, record))
                .isEqualTo(ExperienceStatus.ACTIVE);

        assertThat((String) invoke("shortId", new Class<?>[]{UUID.class}, (Object) null)).isEqualTo("unknown");
        assertThat((String) invoke("shortId", new Class<?>[]{UUID.class}, UUID.fromString(
                "12345678-0000-0000-0000-000000000000"))).isEqualTo("12345678");
        assertThat(this.<List<String>>invoke("stringList", new Class<?>[]{Object.class}, List.of(1, "two")))
                .containsExactly("1", "two");
        assertThat(this.<List<String>>invoke("stringList", new Class<?>[]{Object.class}, "value")).isEmpty();
        assertThat(this.<Set<String>>invoke("terms", new Class<?>[]{String.class}, " ")).isEmpty();
        assertThat(this.<Set<String>>invoke("terms", new Class<?>[]{String.class}, "a ab abc abc def-ghi"))
                .containsExactly("abc", "def-ghi");
        assertThat((String) invoke("normalize", new Class<?>[]{String.class}, (Object) null)).isEmpty();
        assertThat((String) invoke("normalize", new Class<?>[]{String.class}, "ABC")).isEqualTo("abc");
        assertThat((String) invoke("trimToNull", new Class<?>[]{String.class}, " ")).isNull();
        assertThat((String) invoke("trimToNull", new Class<?>[]{String.class}, " value ")).isEqualTo("value");
        assertThat((String) invoke("redact", new Class<?>[]{String.class}, (Object) null)).isEmpty();
        assertThat((String) invoke("nullToValue", new Class<?>[]{String.class, String.class}, " ", "fallback"))
                .isEqualTo("fallback");
        assertThat(bool("containsAny", new Class<?>[]{String.class, String[].class}, "", new String[]{"x"}))
                .isFalse();
        assertThat(bool("containsAny", new Class<?>[]{String.class, String[].class}, "abc", new String[]{"x", "b"}))
                .isTrue();

        properties.setEnabled(false);
        assertThatThrownBy(() -> invoke("ensureEnabled", new Class<?>[]{}))
                .isInstanceOf(ResponseStatusException.class);
        properties.setEnabled(true);
        invoke("ensureEnabled", new Class<?>[]{});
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

    private CompletedRunEvidence completedRun(boolean containsError, boolean nullFallbacks) {
        UUID trajectoryId = UUID.randomUUID();
        return new CompletedRunEvidence(
                trajectoryId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                nullFallbacks ? null : "AGENT",
                containsError ? "FAILED" : "COMPLETED",
                3,
                nullFallbacks ? null : "FINAL",
                containsError,
                "a".repeat(64),
                "b".repeat(64),
                nullFallbacks ? null : Instant.parse("2026-07-02T10:00:00Z"),
                List.of(Map.of("event", "started")),
                "REAL",
                "VERIFIED",
                "c".repeat(64),
                false,
                true,
                UUID.randomUUID(),
                UUID.randomUUID(),
                nullFallbacks ? Map.of("status", "EVALUATED") : Map.of()
        );
    }

    private AgentExperienceCreateRequest request(
            ExperienceType type,
            ExperienceStatus status,
            String title,
            String summary,
            String lesson,
            boolean global
    ) {
        return new AgentExperienceCreateRequest(
                type, status, title, summary, lesson,
                List.of(), List.of(), null, null, null, null,
                List.of(), List.of(), global,
                null, null, null, List.of(), List.of(), List.of(),
                null, List.of(), Map.of(), null, null
        );
    }

    private AgentExperienceConfidenceScorer.Confidence confidence(double overall) {
        return new AgentExperienceConfidenceScorer.Confidence(
                0, 0, 0, 0, 0, 0, overall, List.of());
    }

    private ExperienceStatus effectiveStatus(
            AgentExperienceCreateRequest request,
            AgentExperienceSafetyChecker.SafetyResult safety,
            AgentExperienceConfidenceScorer.Confidence confidence
    ) {
        return invoke(
                "effectiveStatus",
                new Class<?>[]{AgentExperienceCreateRequest.class,
                        AgentExperienceSafetyChecker.SafetyResult.class,
                        AgentExperienceConfidenceScorer.Confidence.class},
                request, safety, confidence);
    }

    private boolean sameScope(AgentExperienceRecord left, AgentExperienceRecord right) {
        return bool("sameScope", new Class<?>[]{AgentExperienceRecord.class, AgentExperienceRecord.class}, left, right);
    }

    private boolean duplicates(AgentExperienceRecord left, AgentExperienceRecord right,
                               double similarity, boolean artifactOverlap) {
        return bool("duplicates", new Class<?>[]{AgentExperienceRecord.class, AgentExperienceRecord.class,
                double.class, boolean.class}, left, right, similarity, artifactOverlap);
    }

    private boolean incompatible(AgentExperienceRecord left, AgentExperienceRecord right) {
        return bool("incompatibleTypes", new Class<?>[]{AgentExperienceRecord.class, AgentExperienceRecord.class},
                left, right);
    }

    private boolean contradicts(AgentExperienceRecord left, AgentExperienceRecord right,
                                double similarity, boolean artifactOverlap) {
        return bool("contradicts", new Class<?>[]{AgentExperienceRecord.class, AgentExperienceRecord.class,
                double.class, boolean.class}, left, right, similarity, artifactOverlap);
    }

    private boolean skillCandidate(AgentExperienceRecord record) {
        return bool("skillPromotionCandidate", new Class<?>[]{AgentExperienceRecord.class}, record);
    }

    private double similarity(AgentExperienceRecord left, AgentExperienceRecord right) {
        return invoke("similarity", new Class<?>[]{AgentExperienceRecord.class, AgentExperienceRecord.class}, left, right);
    }

    private AgentExperienceRecord weaker(AgentExperienceRecord left, AgentExperienceRecord right) {
        return invoke("weaker", new Class<?>[]{AgentExperienceRecord.class, AgentExperienceRecord.class}, left, right);
    }

    private AgentExperienceRecord stronger(AgentExperienceRecord left, AgentExperienceRecord right) {
        return invoke("stronger", new Class<?>[]{AgentExperienceRecord.class, AgentExperienceRecord.class}, left, right);
    }

    private boolean scopeMatches(AgentExperienceRecord record, AgentExperienceRetrieveRequest request) {
        return bool("scopeMatches", new Class<?>[]{AgentExperienceRecord.class, AgentExperienceRetrieveRequest.class},
                record, request);
    }

    private boolean bool(String method, Class<?>[] types, Object... arguments) {
        return invoke(method, types, arguments);
    }

    private Object accessor(Object target, String name) {
        try {
            Method method = target.getClass().getDeclaredMethod(name);
            method.setAccessible(true);
            return method.invoke(target);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    @SuppressWarnings("unchecked")
    private <T> T cast(Object value) {
        return (T) value;
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(String methodName, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = AgentExperienceMemoryService.class.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return (T) method.invoke(service, arguments);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtimeException) throw runtimeException;
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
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
