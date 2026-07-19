package com.svedentsov.qa.tms.application.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.StaleBackgroundAuthorizationException;
import com.svedentsov.qa.tms.api.dto.GenerateDraftRequest;
import com.svedentsov.qa.tms.api.dto.GeneratedTestCasesResponse;
import com.svedentsov.qa.tms.domain.draftgeneration.entity.DraftGenerationRun;
import com.svedentsov.qa.tms.domain.draftgeneration.repository.DraftGenerationRunRepository;
import com.svedentsov.qa.tms.domain.requirement.entity.Requirement;
import com.svedentsov.qa.tms.domain.requirement.entity.RequirementTestCaseLink;
import com.svedentsov.qa.tms.domain.requirement.repository.RequirementRepository;
import com.svedentsov.qa.tms.domain.requirement.repository.RequirementTestCaseLinkRepository;
import com.svedentsov.qa.tms.domain.requirement.service.RequirementService;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.model.TestType;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class DraftGenerationRunServiceTest {

    @Mock
    private DraftGenerationRunRepository runRepository;
    @Mock
    private RequirementRepository requirementRepository;
    @Mock
    private RequirementTestCaseLinkRepository linkRepository;
    @Mock
    private TestCaseRepository testCaseRepository;
    @Mock
    private RequirementService requirementService;
    @Mock
    private BackgroundTaskSupervisor backgroundTaskSupervisor;
    @Mock
    private BackgroundAuthorizationService backgroundAuthorizationService;

    private ObjectMapper objectMapper;
    private DraftGenerationRunService service;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();
        service = new DraftGenerationRunService(
                runRepository,
                requirementRepository,
                linkRepository,
                testCaseRepository,
                requirementService,
                new DraftGenerationQualityService(),
                new DraftGenerationProgressService(),
                objectMapper,
                backgroundTaskSupervisor,
                backgroundAuthorizationService
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void executeRunPersistsAuditSnapshotInsteadOfRawFallback() {
        UUID runId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID requirementId = UUID.randomUUID();
        UUID testCaseId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();

        DraftGenerationRun run = DraftGenerationRun.builder()
                .id(runId)
                .agentName("test-case-draft-generator")
                .projectId(projectId)
                .status(DraftGenerationRun.RunStatus.QUEUED)
                .progress(0)
                .currentStage("QUEUED")
                .requirementIdsJson(json(List.of(requirementId)))
                .settingsJson(json(Map.of(
                        "testTypes", List.of("POSITIVE"),
                        "maxCount", 5,
                        "priority", "HIGH"
                )))
                .additionalContext("Фокус на авторизации")
                .startedAt(now.minusSeconds(3))
                .createdAt(now.minusSeconds(3))
                .updatedAt(now.minusSeconds(3))
                .createdBy("qa-user")
                .build();

        Requirement requirement = Requirement.builder()
                .id(requirementId)
                .projectId(projectId)
                .title("Авторизация пользователя")
                .description("Система должна позволять вход по email и паролю.")
                .priority(Requirement.RequirementPriority.HIGH)
                .createdAt(now.minusSeconds(2))
                .build();

        TestCase testCase = TestCase.builder()
                .id(testCaseId)
                .projectId(projectId)
                .title("Успешная авторизация пользователя")
                .description("Проверка входа с корректными учетными данными.")
                .type(TestType.POSITIVE)
                .priority(Priority.HIGH)
                .status(TestCaseStatus.DRAFT)
                .stepsJson(Json.of("[{\"step\":1,\"action\":\"Открыть форму входа\"}]"))
                .expectedResult("Пользователь успешно входит в систему.")
                .inputTokens(100L)
                .outputTokens(80L)
                .generationDurationMs(250L)
                .createdAt(now.minusSeconds(1))
                .build();

        RequirementTestCaseLink link = RequirementTestCaseLink.builder()
                .requirementId(requirementId)
                .testCaseId(testCaseId)
                .linkType(RequirementTestCaseLink.LinkType.COVERS)
                .confidence(0.96f)
                .isActive(true)
                .createdAt(now)
                .build();

        when(runRepository.findById(runId)).thenReturn(Mono.just(run));
        when(runRepository.save(any(DraftGenerationRun.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(requirementRepository.findAllById(any(Iterable.class))).thenReturn(Flux.just(requirement));
        when(requirementService.generateDraftsFromRequirements(
                eq(projectId),
                eq(List.of(requirementId)),
                any(GenerateDraftRequest.class),
                eq("qa-user")
        )).thenReturn(Mono.just(new GeneratedTestCasesResponse(
                null,
                projectId,
                "test-case-draft-generator",
                now,
                now,
                List.of(testCaseId)
        )));
        when(testCaseRepository.findAllById(any(Iterable.class))).thenReturn(Flux.just(testCase));
        when(linkRepository.findByProjectId(projectId)).thenReturn(Flux.just(link));

        StepVerifier.create(service.executeRun(runId))
                .assertNext(response -> {
                    assertEquals("COMPLETED", response.status());
                    assertEquals("PASS", response.verdict());
                    assertNotNull(response.result());

                    String raw = response.result().rawLlmResponse();
                    assertNotNull(raw);
                    assertTrue(raw.contains("Audit snapshot прогона генерации черновиков тест-кейсов"));
                    assertTrue(raw.contains("Настройки генерации"));
                    assertTrue(raw.contains("Скомпилированный источник"));
                    assertTrue(raw.contains("Извлеченный JSON"));
                    assertTrue(raw.contains("Авторизация пользователя"));
                    assertFalse(raw.contains("Структурированный результат восстановлен из сохраненных черновиков"));
                })
                .verifyComplete();
    }

    @Test
    void staleAuthorizationPreventsAsyncRunFromBeingDetached() {
        UUID runId = UUID.randomUUID();
        when(backgroundAuthorizationService.captureLease(any(), any()))
                .thenReturn(Mono.error(new StaleBackgroundAuthorizationException()));

        StepVerifier.create(service.executeRunAsync(runId))
                .expectError(StaleBackgroundAuthorizationException.class)
                .verify();

        verifyNoInteractions(backgroundTaskSupervisor);
    }

    private Json json(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsBytes(value));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
