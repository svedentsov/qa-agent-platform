package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeTmsEvidenceRegistrar;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.tms.api.dto.CloneDto.CloneRequest;
import com.svedentsov.qa.tms.api.dto.CloneDto.CloneResponse;
import com.svedentsov.qa.tms.api.dto.CreateTestCaseRequest;
import com.svedentsov.qa.tms.api.dto.ImportFromKnowledgeRequest;
import com.svedentsov.qa.tms.api.dto.QuickEditDto.QuickEditRequest;
import com.svedentsov.qa.tms.api.dto.QuickEditDto.QuickEditResponse;
import com.svedentsov.qa.tms.api.dto.SourceResponse;
import com.svedentsov.qa.tms.api.dto.TestCaseResponse;
import com.svedentsov.qa.tms.api.dto.TestCaseStep;
import com.svedentsov.qa.tms.api.dto.UpdateTestCaseRequest;
import com.svedentsov.qa.tms.application.mapper.TestCaseMapper;
import com.svedentsov.qa.tms.application.service.CloneService;
import com.svedentsov.qa.tms.application.service.SourceService;
import com.svedentsov.qa.tms.application.service.TestCaseCrudService;
import com.svedentsov.qa.tms.application.service.TestCaseWorkflowService;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCaseSource;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.model.TestType;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseSourceRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TmsTestCaseCommandExecutorTest {

    private static final UUID TEST_CASE_ID = UUID.fromString("114830ce-6bb5-43db-811a-01d9cc0c4db0");
    private static final UUID PROJECT_ID = UUID.fromString("798dd840-b2a0-48dc-b2e7-aa141400e1ca");
    private static final UUID CLONED_ID = UUID.fromString("2dfb08f8-9a2e-4280-bf58-7cab3be0ab5d");
    private static final UUID CREATED_ID = UUID.fromString("ec4f961c-7fe8-49d2-a7e0-dcf0e5b83615");

    @Test
    void createsTestCaseThroughCrudServiceWithMetadataAndContextUser() {
        TestCaseCrudService crudService = mock(TestCaseCrudService.class);
        TmsTestCaseCreateCommandExecutor executor = new TmsTestCaseCreateCommandExecutor(
                crudService,
                mock(TestCaseSourceRepository.class),
                mock(SourceService.class)
        );
        when(crudService.createTestCase(any(CreateTestCaseRequest.class), eq("user-7")))
                .thenReturn(Mono.just(testCaseResponse("Card payment smoke")));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(createCommand()))
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                new RequestIdentity("igor", "user-7", List.of(), List.of())
                        )))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.oldValue()).isNull();
                    assertThat(result.newValue()).isEqualTo(String.valueOf(CREATED_ID));
                    assertThat(result.details()).containsEntry("testCaseId", String.valueOf(CREATED_ID));
                    assertThat(result.details()).containsEntry("projectId", String.valueOf(PROJECT_ID));
                    assertThat(result.details()).containsEntry("title", "Card payment smoke");
                })
                .verifyComplete();

        ArgumentCaptor<CreateTestCaseRequest> requestCaptor = ArgumentCaptor.forClass(CreateTestCaseRequest.class);
        verify(crudService).createTestCase(requestCaptor.capture(), eq("user-7"));
        CreateTestCaseRequest request = requestCaptor.getValue();
        assertThat(request.projectId()).isEqualTo(PROJECT_ID);
        assertThat(request.title()).isEqualTo("Card payment smoke");
        assertThat(request.description()).isEqualTo("Successful card payment");
        assertThat(request.type()).isEqualTo(TestType.POSITIVE);
        assertThat(request.priority()).isEqualTo(Priority.MEDIUM);
        assertThat(request.status()).isEqualTo(TestCaseStatus.DRAFT);
        assertThat(request.expectedResult()).isEqualTo("Order is paid");
        assertThat(request.steps()).hasSize(1);
        assertThat(request.steps().get(0).action()).isEqualTo("Successful card payment");
        assertThat(request.testData()).containsEntry("source", "agent-runtime-deterministic-command");
    }

    @Test
    void createsTestCaseOnceForAcceptedUserTurn() {
        UUID acceptedTurnId = UUID.randomUUID();
        TestCaseCrudService crudService = mock(TestCaseCrudService.class);
        TmsTestCaseCreateCommandExecutor executor = new TmsTestCaseCreateCommandExecutor(
                crudService,
                mock(TestCaseSourceRepository.class),
                mock(SourceService.class)
        );
        when(crudService.findByAgentCreationTurnId(acceptedTurnId)).thenReturn(Mono.empty());
        when(crudService.createTestCase(
                any(CreateTestCaseRequest.class),
                eq("agent"),
                eq(acceptedTurnId)
        )).thenReturn(Mono.just(testCaseResponse("Card payment smoke")));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(
                        createCommand(),
                        Map.of(),
                        runtimeState(acceptedTurnId)
                )))
                .assertNext(result -> assertThat(result.details())
                        .containsEntry("acceptedTurnId", acceptedTurnId.toString())
                        .containsEntry("idempotentReplay", false)
                        .containsEntry("testCaseId", CREATED_ID.toString()))
                .verifyComplete();

        verify(crudService).createTestCase(
                any(CreateTestCaseRequest.class),
                eq("agent"),
                eq(acceptedTurnId)
        );
    }

    @Test
    void reusesCreatedTestCaseWhenSameAcceptedUserTurnIsRegenerated() {
        UUID acceptedTurnId = UUID.randomUUID();
        TestCaseCrudService crudService = mock(TestCaseCrudService.class);
        TmsTestCaseCreateCommandExecutor executor = new TmsTestCaseCreateCommandExecutor(
                crudService,
                mock(TestCaseSourceRepository.class),
                mock(SourceService.class)
        );
        when(crudService.findByAgentCreationTurnId(acceptedTurnId))
                .thenReturn(Mono.just(testCaseResponse("Card payment smoke")));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(
                        createCommand(),
                        Map.of(),
                        runtimeState(acceptedTurnId)
                )))
                .assertNext(result -> {
                    assertThat(result.newValue()).isEqualTo(CREATED_ID.toString());
                    assertThat(result.details())
                            .containsEntry("acceptedTurnId", acceptedTurnId.toString())
                            .containsEntry("idempotentReplay", true);
                })
                .verifyComplete();

        verify(crudService, never()).createTestCase(
                any(CreateTestCaseRequest.class),
                eq("agent"),
                eq(acceptedTurnId)
        );
    }

    @Test
    void resolvesConcurrentCreateConflictToTheExistingTurnResult() {
        UUID acceptedTurnId = UUID.randomUUID();
        TestCaseCrudService crudService = mock(TestCaseCrudService.class);
        TmsTestCaseCreateCommandExecutor executor = new TmsTestCaseCreateCommandExecutor(
                crudService,
                mock(TestCaseSourceRepository.class),
                mock(SourceService.class)
        );
        when(crudService.findByAgentCreationTurnId(acceptedTurnId))
                .thenReturn(
                        Mono.empty(),
                        Mono.just(testCaseResponse("Card payment smoke"))
                );
        when(crudService.createTestCase(
                any(CreateTestCaseRequest.class),
                eq("agent"),
                eq(acceptedTurnId)
        )).thenReturn(Mono.error(new org.springframework.dao.DataIntegrityViolationException(
                "duplicate accepted turn"
        )));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(
                        createCommand(),
                        Map.of(),
                        runtimeState(acceptedTurnId)
                )))
                .assertNext(result -> {
                    assertThat(result.newValue()).isEqualTo(CREATED_ID.toString());
                    assertThat(result.details()).containsEntry("idempotentReplay", true);
                })
                .verifyComplete();
    }

    @Test
    void canonicalizesQuickEditFieldBeforeCallingCloneService() {
        CloneService cloneService = mock(CloneService.class);
        TmsTestCaseQuickEditCommandExecutor executor = new TmsTestCaseQuickEditCommandExecutor(
                cloneService,
                mock(TestCaseCrudService.class)
        );
        when(cloneService.quickEdit(any(QuickEditRequest.class), eq("agent")))
                .thenReturn(Mono.just(new QuickEditResponse(TEST_CASE_ID, "expectedresult", "Old", "JWT valid", null)));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(command(
                        DeterministicCommandIntent.UPDATE_FIELD,
                        "expected result",
                        "JWT valid"
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.oldValue()).isEqualTo("Old");
                    assertThat(result.newValue()).isEqualTo("JWT valid");
                    assertThat(result.details()).containsEntry("field", "expectedresult");
                })
                .verifyComplete();

        ArgumentCaptor<QuickEditRequest> requestCaptor = ArgumentCaptor.forClass(QuickEditRequest.class);
        verify(cloneService).quickEdit(requestCaptor.capture(), eq("agent"));
        assertThat(requestCaptor.getValue().testCaseId()).isEqualTo(TEST_CASE_ID);
        assertThat(requestCaptor.getValue().field()).isEqualTo("expectedresult");
        assertThat(requestCaptor.getValue().newValue()).isEqualTo("JWT valid");
    }

    @Test
    void reportsMissingQuickEditTargetAsValidationFailureWithoutSideEffect() {
        CloneService cloneService = mock(CloneService.class);
        TmsTestCaseQuickEditCommandExecutor executor = new TmsTestCaseQuickEditCommandExecutor(
                cloneService,
                mock(TestCaseCrudService.class)
        );
        when(cloneService.quickEdit(any(QuickEditRequest.class), eq("agent")))
                .thenReturn(Mono.empty());

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(command(
                        DeterministicCommandIntent.UPDATE_FIELD,
                        "priority",
                        "HIGH"
                ))))
                .assertNext(result -> {
                    assertThat(result.status())
                            .isEqualTo(DeterministicCommandExecutionStatus.VALIDATION_FAILED);
                    assertThat(result.summary())
                            .contains("Тест-кейс не найден")
                            .contains(TEST_CASE_ID.toString())
                            .contains("Изменения не выполнялись");
                })
                .verifyComplete();
    }

    @Test
    void rejectsUnsupportedQuickEditFieldBeforeServiceCall() {
        TmsTestCaseQuickEditCommandExecutor executor = new TmsTestCaseQuickEditCommandExecutor(
                mock(CloneService.class),
                mock(TestCaseCrudService.class)
        );

        DeterministicCommandValidationResult result = executor.validate(new DeterministicCommandExecutionRequest(command(
                DeterministicCommandIntent.UPDATE_FIELD,
                "scenario",
                "new scenario"
        )));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("Unsupported TMS test case field");
    }

    @Test
    void rejectsUnknownStatusBeforeServiceCall() {
        TmsTestCaseQuickEditCommandExecutor executor = new TmsTestCaseQuickEditCommandExecutor(
                mock(CloneService.class),
                mock(TestCaseCrudService.class)
        );

        DeterministicCommandValidationResult result = executor.validate(
                new DeterministicCommandExecutionRequest(command(
                        DeterministicCommandIntent.UPDATE_FIELD,
                        "status",
                        "ЗАВЕРШЁН НАВСЕГДА"
                ))
        );

        assertThat(result.valid()).isFalse();
        assertThat(result.message())
                .contains("Invalid status value")
                .contains("ЗАВЕРШЁН НАВСЕГДА");
    }

    @Test
    void updatesPriorityAndExpectedResultAtomicallyWithoutChangingOtherFields() {
        CloneService cloneService = mock(CloneService.class);
        TestCaseCrudService crudService = mock(TestCaseCrudService.class);
        TmsTestCaseQuickEditCommandExecutor executor =
                new TmsTestCaseQuickEditCommandExecutor(cloneService, crudService);
        String nextExpectedResult = "Значение 37 принимается, значение 38 отклоняется";
        List<TestCaseStep> steps = List.of(
                new TestCaseStep(1, "Enter 37", null, "Accepted"),
                new TestCaseStep(2, "Enter 38", null, "Rejected")
        );
        when(crudService.getTestCase(TEST_CASE_ID))
                .thenReturn(Mono.just(testCaseResponse(
                        TEST_CASE_ID,
                        "Boundary quantity",
                        steps,
                        Priority.HIGH,
                        "Old expected result"
                )));
        when(crudService.updateTestCase(
                eq(TEST_CASE_ID),
                any(UpdateTestCaseRequest.class),
                eq("user-7")
        )).thenReturn(Mono.just(testCaseResponse(
                TEST_CASE_ID,
                "Boundary quantity",
                steps,
                Priority.MEDIUM,
                nextExpectedResult
        )));
        DeterministicCommandExtraction command = atomicPriorityAndExpectedResultCommand(
                nextExpectedResult
        );

        assertThat(executor.validate(new DeterministicCommandExecutionRequest(command)).valid())
                .isTrue();
        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(command))
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                new RequestIdentity("igor", "user-7", List.of(), List.of())
                        )))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(
                            DeterministicCommandExecutionStatus.EXECUTED
                    );
                    assertThat(result.details())
                            .containsEntry("atomic", true)
                            .containsEntry("testCaseId", TEST_CASE_ID.toString());
                    assertThat(result.newValue()).isEqualTo(Map.of(
                            TmsTestCaseCommandFields.PRIORITY, "MEDIUM",
                            TmsTestCaseCommandFields.EXPECTED_RESULT, nextExpectedResult
                    ));
                })
                .verifyComplete();

        ArgumentCaptor<UpdateTestCaseRequest> requestCaptor =
                ArgumentCaptor.forClass(UpdateTestCaseRequest.class);
        verify(crudService).updateTestCase(
                eq(TEST_CASE_ID),
                requestCaptor.capture(),
                eq("user-7")
        );
        UpdateTestCaseRequest request = requestCaptor.getValue();
        assertThat(request.title()).isEqualTo("Boundary quantity");
        assertThat(request.description()).isEqualTo("Successful card payment");
        assertThat(request.type()).isEqualTo(TestType.POSITIVE);
        assertThat(request.priority()).isEqualTo(Priority.MEDIUM);
        assertThat(request.status()).isEqualTo(TestCaseStatus.DRAFT);
        assertThat(request.steps()).isEqualTo(steps);
        assertThat(request.expectedResult()).isEqualTo(nextExpectedResult);
        assertThat(request.testData()).isEmpty();
    }

    @Test
    void createsTestCaseWithNumberedStepsFromCommandMetadata() {
        TestCaseCrudService crudService = mock(TestCaseCrudService.class);
        TmsTestCaseCreateCommandExecutor executor = new TmsTestCaseCreateCommandExecutor(
                crudService,
                mock(TestCaseSourceRepository.class),
                mock(SourceService.class)
        );
        when(crudService.createTestCase(any(CreateTestCaseRequest.class), eq("agent")))
                .thenReturn(Mono.just(testCaseResponse("Card payment smoke")));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(createCommandWithSteps())))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.details()).containsEntry("stepCount", 3);
                })
                .verifyComplete();

        ArgumentCaptor<CreateTestCaseRequest> requestCaptor = ArgumentCaptor.forClass(CreateTestCaseRequest.class);
        verify(crudService).createTestCase(requestCaptor.capture(), eq("agent"));
        CreateTestCaseRequest request = requestCaptor.getValue();
        assertThat(request.steps()).hasSize(3);
        assertThat(request.steps()).extracting(TestCaseStep::order).containsExactly(1, 2, 3);
        assertThat(request.steps()).extracting(TestCaseStep::action)
                .containsExactly("Open payment form", "Enter valid card", "Confirm payment");
    }

    @Test
    void persistsImportedKnowledgeSourceForAttachedPage() {
        UUID acceptedTurnId = UUID.randomUUID();
        UUID knowledgePageId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        TestCaseCrudService crudService = mock(TestCaseCrudService.class);
        TestCaseSourceRepository sourceRepository = mock(TestCaseSourceRepository.class);
        SourceService sourceService = mock(SourceService.class);
        TmsTestCaseCreateCommandExecutor executor = new TmsTestCaseCreateCommandExecutor(
                crudService,
                sourceRepository,
                sourceService
        );
        TestCaseSource source = TestCaseSource.builder()
                .id(sourceId)
                .projectId(PROJECT_ID)
                .sourceType(TestCaseSource.SourceType.KNOWLEDGE_PAGE)
                .knowledgePageId(knowledgePageId.toString())
                .title("Checkout requirement")
                .build();
        when(sourceRepository
                .findFirstByProjectIdAndSourceTypeAndKnowledgePageIdOrderByCreatedAtDesc(
                        PROJECT_ID,
                        TestCaseSource.SourceType.KNOWLEDGE_PAGE,
                        knowledgePageId.toString()
                ))
                .thenReturn(Mono.just(source));
        when(crudService.findByAgentCreationTurnId(acceptedTurnId)).thenReturn(Mono.empty());
        when(crudService.createTestCase(
                any(CreateTestCaseRequest.class),
                eq("agent"),
                eq(acceptedTurnId)
        )).thenReturn(Mono.just(testCaseResponse("Card payment smoke")));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(
                        createCommand(),
                        Map.of(),
                        runtimeState(acceptedTurnId, List.of(knowledgePageId))
                )))
                .assertNext(result -> assertThat(result.details())
                        .containsEntry("sourceId", sourceId.toString())
                        .containsEntry("knowledgePageId", knowledgePageId.toString())
                        .containsEntry("sourceAutoImported", false))
                .verifyComplete();

        ArgumentCaptor<CreateTestCaseRequest> requestCaptor =
                ArgumentCaptor.forClass(CreateTestCaseRequest.class);
        verify(crudService).createTestCase(
                requestCaptor.capture(),
                eq("agent"),
                eq(acceptedTurnId)
        );
        assertThat(requestCaptor.getValue().sourceId()).isEqualTo(sourceId);
        verify(sourceService, never()).importFromKnowledge(
                any(ImportFromKnowledgeRequest.class),
                any(String.class)
        );
    }

    @Test
    void importsAttachedKnowledgePageIntoTargetProjectBeforeCreatingTestCase() {
        UUID acceptedTurnId = UUID.randomUUID();
        UUID knowledgePageId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        TestCaseCrudService crudService = mock(TestCaseCrudService.class);
        TestCaseSourceRepository sourceRepository = mock(TestCaseSourceRepository.class);
        SourceService sourceService = mock(SourceService.class);
        TmsTestCaseCreateCommandExecutor executor = new TmsTestCaseCreateCommandExecutor(
                crudService,
                sourceRepository,
                sourceService
        );
        when(sourceRepository
                .findFirstByProjectIdAndSourceTypeAndKnowledgePageIdOrderByCreatedAtDesc(
                        PROJECT_ID,
                        TestCaseSource.SourceType.KNOWLEDGE_PAGE,
                        knowledgePageId.toString()
                ))
                .thenReturn(Mono.empty());
        when(sourceService.importFromKnowledge(
                any(ImportFromKnowledgeRequest.class),
                eq("agent")
        )).thenReturn(Mono.just(new SourceResponse(
                sourceId,
                PROJECT_ID,
                TestCaseSource.SourceType.KNOWLEDGE_PAGE,
                "Checkout requirement",
                "Boundary 37/38",
                "content-hash",
                null,
                "agent",
                null
        )));
        when(crudService.findByAgentCreationTurnId(acceptedTurnId)).thenReturn(Mono.empty());
        when(crudService.createTestCase(
                any(CreateTestCaseRequest.class),
                eq("agent"),
                eq(acceptedTurnId)
        )).thenReturn(Mono.just(testCaseResponse("Card payment smoke")));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(
                        createCommand(),
                        Map.of(),
                        runtimeState(acceptedTurnId, List.of(knowledgePageId))
                )))
                .assertNext(result -> assertThat(result.details())
                        .containsEntry("sourceId", sourceId.toString())
                        .containsEntry("knowledgePageId", knowledgePageId.toString())
                        .containsEntry("sourceAutoImported", true))
                .verifyComplete();

        ArgumentCaptor<ImportFromKnowledgeRequest> importCaptor =
                ArgumentCaptor.forClass(ImportFromKnowledgeRequest.class);
        verify(sourceService).importFromKnowledge(importCaptor.capture(), eq("agent"));
        assertThat(importCaptor.getValue().projectId()).isEqualTo(PROJECT_ID);
        assertThat(importCaptor.getValue().knowledgePageId()).isEqualTo(knowledgePageId.toString());

        ArgumentCaptor<CreateTestCaseRequest> createCaptor =
                ArgumentCaptor.forClass(CreateTestCaseRequest.class);
        verify(crudService).createTestCase(
                createCaptor.capture(),
                eq("agent"),
                eq(acceptedTurnId)
        );
        assertThat(createCaptor.getValue().sourceId()).isEqualTo(sourceId);
    }

    @Test
    void updatesSpecificStepThroughCrudServiceWithoutDroppingOtherFields() {
        CloneService cloneService = mock(CloneService.class);
        TestCaseCrudService crudService = mock(TestCaseCrudService.class);
        TmsTestCaseQuickEditCommandExecutor executor = new TmsTestCaseQuickEditCommandExecutor(cloneService, crudService);
        List<TestCaseStep> existingSteps = List.of(
                new TestCaseStep(1, "Open payment form"),
                new TestCaseStep(2, "Enter valid card"),
                new TestCaseStep(3, "Confirm payment")
        );
        when(crudService.getTestCase(TEST_CASE_ID))
                .thenReturn(Mono.just(testCaseResponse("Card payment smoke", existingSteps)));
        when(crudService.updateTestCase(eq(TEST_CASE_ID), any(UpdateTestCaseRequest.class), eq("user-7")))
                .thenReturn(Mono.just(testCaseResponse(
                        "Card payment smoke",
                        List.of(
                                new TestCaseStep(1, "Open payment form"),
                                new TestCaseStep(2, "Enter valid card and CVV"),
                                new TestCaseStep(3, "Confirm payment")
                        )
                )));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(stepCommand(2, "Enter valid card and CVV")))
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                new RequestIdentity("igor", "user-7", List.of(), List.of())
                        )))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.oldValue()).isEqualTo("Enter valid card");
                    assertThat(result.newValue()).isEqualTo("Enter valid card and CVV");
                    assertThat(result.details()).containsEntry("field", "stepaction");
                    assertThat(result.details()).containsEntry("stepOrder", 2);
                })
                .verifyComplete();

        ArgumentCaptor<UpdateTestCaseRequest> requestCaptor = ArgumentCaptor.forClass(UpdateTestCaseRequest.class);
        verify(crudService).updateTestCase(eq(TEST_CASE_ID), requestCaptor.capture(), eq("user-7"));
        UpdateTestCaseRequest request = requestCaptor.getValue();
        assertThat(request.title()).isEqualTo("Card payment smoke");
        assertThat(request.description()).isEqualTo("Successful card payment");
        assertThat(request.type()).isEqualTo(TestType.POSITIVE);
        assertThat(request.priority()).isEqualTo(Priority.MEDIUM);
        assertThat(request.status()).isEqualTo(TestCaseStatus.DRAFT);
        assertThat(request.expectedResult()).isEqualTo("Order is paid");
        assertThat(request.steps()).extracting(TestCaseStep::action)
                .containsExactly("Open payment form", "Enter valid card and CVV", "Confirm payment");
    }

    @Test
    void updatesSpecificStepExpectedResultThroughCrudService() {
        CloneService cloneService = mock(CloneService.class);
        TestCaseCrudService crudService = mock(TestCaseCrudService.class);
        TmsTestCaseQuickEditCommandExecutor executor = new TmsTestCaseQuickEditCommandExecutor(cloneService, crudService);
        List<TestCaseStep> existingSteps = List.of(
                new TestCaseStep(1, "Open payment form", null, "Form is open"),
                new TestCaseStep(2, "Enter valid card", null, "Card is accepted"),
                new TestCaseStep(3, "Confirm payment", null, "Payment is sent")
        );
        when(crudService.getTestCase(TEST_CASE_ID))
                .thenReturn(Mono.just(testCaseResponse("Card payment smoke", existingSteps)));
        when(crudService.updateTestCase(eq(TEST_CASE_ID), any(UpdateTestCaseRequest.class), eq("user-7")))
                .thenReturn(Mono.just(testCaseResponse(
                        "Card payment smoke",
                        List.of(
                                new TestCaseStep(1, "Open payment form", null, "Form is open"),
                                new TestCaseStep(2, "Enter valid card", null, "Receipt is visible"),
                                new TestCaseStep(3, "Confirm payment", null, "Payment is sent")
                        )
                )));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(stepExpectedResultCommand(2, "Receipt is visible")))
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                new RequestIdentity("igor", "user-7", List.of(), List.of())
                        )))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.oldValue()).isEqualTo("Card is accepted");
                    assertThat(result.newValue()).isEqualTo("Receipt is visible");
                    assertThat(result.details()).containsEntry("field", "stepexpectedresult");
                    assertThat(result.details()).containsEntry("stepOrder", 2);
                })
                .verifyComplete();

        ArgumentCaptor<UpdateTestCaseRequest> requestCaptor = ArgumentCaptor.forClass(UpdateTestCaseRequest.class);
        verify(crudService).updateTestCase(eq(TEST_CASE_ID), requestCaptor.capture(), eq("user-7"));
        UpdateTestCaseRequest request = requestCaptor.getValue();
        assertThat(request.title()).isEqualTo("Card payment smoke");
        assertThat(request.expectedResult()).isEqualTo("Order is paid");
        assertThat(request.steps()).extracting(TestCaseStep::action)
                .containsExactly("Open payment form", "Enter valid card", "Confirm payment");
        assertThat(request.steps()).extracting(TestCaseStep::expectedResult)
                .containsExactly("Form is open", "Receipt is visible", "Payment is sent");
    }

    @Test
    void listsExistingTestCaseTitlesWithoutUsingRag() {
        TestCaseRepository repository = mock(TestCaseRepository.class);
        TmsTestCaseReadOnlyCommandExecutor executor = new TmsTestCaseReadOnlyCommandExecutor(repository);
        when(repository.findAllByStatusNotOrderByCreatedAtDesc(TestCaseStatus.ARCHIVED))
                .thenReturn(Flux.just(
                        testCaseEntity("CODEX_V318_RU_FIX_1783523420998"),
                        testCaseEntity("Позитивный сценарий возврата оплаты на банковскую карту")
                ));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(listCommand(5, "", null))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.summary())
                            .contains("Нашёл 2")
                            .contains("1. CODEX_V318_RU_FIX_1783523420998")
                            .contains("2. Позитивный сценарий возврата оплаты на банковскую карту");
                    assertThat(result.newValue()).isEqualTo(List.of(
                            "CODEX_V318_RU_FIX_1783523420998",
                            "Позитивный сценарий возврата оплаты на банковскую карту"
                    ));
                    assertThat(result.details())
                            .containsEntry("readOnly", true)
                            .containsEntry("evidenceType", "TMS_TEST_CASE_TITLE_LOOKUP")
                            .containsEntry("returnedCount", 2);
                })
                .verifyComplete();
    }

    @Test
    void readOnlyListRegistersExactSnapshotsAtDeterministicReadBoundary() {
        TestCaseRepository repository = mock(TestCaseRepository.class);
        TestCaseMapper mapper = mock(TestCaseMapper.class);
        AgentRuntimeTmsEvidenceRegistrar evidenceRegistrar = mock(AgentRuntimeTmsEvidenceRegistrar.class);
        AgentRuntimeState runtimeState = mock(AgentRuntimeState.class);
        TestCase entity = testCaseEntity("Ограничение количества товаров — 50 позиций");
        TestCaseResponse snapshot = testCaseResponse(
                entity.getId(),
                entity.getTitle(),
                List.of(),
                Priority.MEDIUM,
                entity.getExpectedResult()
        );
        when(repository.searchByTextInProject(PROJECT_ID, "ограничению количества товаров", 20, 0))
                .thenReturn(Flux.just(entity));
        when(mapper.toTestCaseResponse(entity)).thenReturn(snapshot);
        when(evidenceRegistrar.registerTitleLookup(
                runtimeState,
                List.of(snapshot),
                "DETERMINISTIC_COMMAND"
        ))
                .thenReturn(Mono.empty());
        TmsTestCaseReadOnlyCommandExecutor executor = new TmsTestCaseReadOnlyCommandExecutor(
                repository,
                mapper,
                Optional.of(evidenceRegistrar)
        );

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(
                        listCommand(5, "ограничению количества товаров", PROJECT_ID),
                        Map.of(),
                        runtimeState
                )))
                .assertNext(result -> assertThat(result.details())
                        .containsEntry("sourceCount", 1)
                        .containsEntry("testCaseIds", List.of(entity.getId().toString())))
                .verifyComplete();

        verify(evidenceRegistrar).registerTitleLookup(
                runtimeState,
                List.of(snapshot),
                "DETERMINISTIC_COMMAND"
        );
    }

    @Test
    void projectScopedRunLookupFallsBackToVisibleCaseWhenFtsReturnsNothing() {
        TestCaseRepository repository = mock(TestCaseRepository.class);
        TmsTestCaseReadOnlyCommandExecutor executor = new TmsTestCaseReadOnlyCommandExecutor(repository);
        String query = "ограничению количества товаров AE2E-20260726-140726-ACAAF5";
        TestCase entity = testCaseEntity(
                "[AE2E-20260726-140726-ACAAF5] Проверка верхней границы количества товаров"
        );
        when(repository.searchByTextInProject(PROJECT_ID, query, 20, 0))
                .thenReturn(Flux.empty());
        when(repository.findAllByProjectIdAndStatusNotOrderByCreatedAtDesc(
                PROJECT_ID,
                TestCaseStatus.ARCHIVED
        )).thenReturn(Flux.just(entity));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(
                        listCommand(5, query, PROJECT_ID)
                )))
                .assertNext(result -> {
                    assertThat(result.newValue()).isEqualTo(List.of(entity.getTitle()));
                    assertThat(result.details())
                            .containsEntry("sourceCount", 1)
                            .containsEntry("testCaseIds", List.of(entity.getId().toString()));
                })
                .verifyComplete();
    }

    @Test
    void listsRelatedTestCaseTitlesWithFallbackWhenSearchIndexIsEmpty() {
        TestCaseRepository repository = mock(TestCaseRepository.class);
        TmsTestCaseReadOnlyCommandExecutor executor = new TmsTestCaseReadOnlyCommandExecutor(repository);
        when(repository.searchByText("оплаты банковской картой", 20, 0)).thenReturn(Flux.empty());
        when(repository.findAllByStatusNotOrderByCreatedAtDesc(TestCaseStatus.ARCHIVED))
                .thenReturn(Flux.just(
                        testCaseEntity("Позитивный сценарий возврата оплаты на банковскую карту"),
                        testCaseEntity("Проверка авторизации пользователя")
                ));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(listCommand(
                        5,
                        "оплаты банковской картой",
                        null
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.summary())
                            .contains("по запросу \"оплаты банковской картой\"")
                            .contains("Позитивный сценарий возврата оплаты на банковскую карту")
                            .doesNotContain("Проверка авторизации пользователя");
                    assertThat(result.newValue()).isEqualTo(List.of(
                            "Позитивный сценарий возврата оплаты на банковскую карту"
                    ));
                    assertThat(result.details()).containsEntry("query", "оплаты банковской картой");
                })
                .verifyComplete();
    }

    @Test
    void readOnlyListSupportsAndValidatesOnlyExactCommands() {
        TmsTestCaseReadOnlyCommandExecutor executor = new TmsTestCaseReadOnlyCommandExecutor(
                mock(TestCaseRepository.class));
        assertThat(executor.supports(null)).isFalse();
        assertThat(executor.supports(listCommand(5, "", null))).isTrue();
        assertThat(executor.supports(command(DeterministicCommandIntent.UPDATE_FIELD,
                "title", "new"))).isFalse();
        assertThat(executor.validate(null).valid()).isFalse();

        DeterministicCommandExtraction invalidProject = new DeterministicCommandExtraction(
                DeterministicCommandDomain.TMS, DeterministicCommandIntent.LIST, "testCase",
                "bad-uuid", "title", "", DeterministicCommandRisk.LOW, false, 1,
                "test", "list", Map.of());
        assertThat(executor.validate(new DeterministicCommandExecutionRequest(invalidProject)).valid())
                .isFalse();
        assertThat(executor.validate(new DeterministicCommandExecutionRequest(
                listCommand(5, "", PROJECT_ID))).valid()).isTrue();
    }

    @Test
    void readOnlyListUsesProjectSearchFiltersArchivedAndBuildsEmptySummary() {
        TestCaseRepository repository = mock(TestCaseRepository.class);
        TmsTestCaseReadOnlyCommandExecutor executor = new TmsTestCaseReadOnlyCommandExecutor(repository);
        TestCase archived = testCaseEntity("Archived card case");
        archived.setStatus(TestCaseStatus.ARCHIVED);
        TestCase visible = testCaseEntity("Visible card case");
        when(repository.searchByTextInProject(PROJECT_ID, "card", 100, 0))
                .thenReturn(Flux.just(archived, visible));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(
                        listCommand(100, "card", PROJECT_ID))))
                .assertNext(result -> {
                    assertThat(result.newValue()).isEqualTo(List.of("Visible card case"));
                    assertThat(result.details()).containsEntry("projectId", PROJECT_ID.toString())
                            .containsEntry("limit", 100);
                })
                .verifyComplete();

        when(repository.searchByTextInProject(PROJECT_ID, "missing", 60, 0))
                .thenReturn(Flux.empty());
        when(repository.findAllByProjectIdAndStatusNotOrderByCreatedAtDesc(
                PROJECT_ID, TestCaseStatus.ARCHIVED)).thenReturn(Flux.empty());
        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(
                        listCommand(0, "missing", PROJECT_ID))))
                .assertNext(result -> {
                    assertThat(result.newValue()).isEqualTo(List.of());
                    assertThat(result.summary()).contains("missing").contains(PROJECT_ID.toString());
                    assertThat(result.details()).containsEntry("limit", 20)
                            .containsEntry("returnedCount", 0);
                })
                .verifyComplete();
    }

    @Test
    void fallbackTokenizationSupportsStopWordsStemsAndBlankTitles() {
        TestCaseRepository repository = mock(TestCaseRepository.class);
        TmsTestCaseReadOnlyCommandExecutor executor = new TmsTestCaseReadOnlyCommandExecutor(repository);
        TestCase blank = testCaseEntity("   ");
        TestCase payment = testCaseEntity("Payment receipt");
        when(repository.searchByText("test case list", 20, 0)).thenReturn(Flux.empty());
        when(repository.searchByText("payments", 20, 0)).thenReturn(Flux.empty());
        when(repository.findAllByStatusNotOrderByCreatedAtDesc(TestCaseStatus.ARCHIVED))
                .thenReturn(Flux.just(blank, payment));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(
                        listCommand(5, "test case list", null))))
                .assertNext(result -> assertThat(result.newValue())
                        .isEqualTo(List.of("Payment receipt")))
                .verifyComplete();
        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(
                        listCommand(5, "payments", null))))
                .assertNext(result -> assertThat(result.newValue())
                        .isEqualTo(List.of("Payment receipt")))
                .verifyComplete();
    }

    @Test
    void privateTextHelpersCoverEveryStopTokenAndLimitRepresentation() throws Exception {
        TmsTestCaseReadOnlyCommandExecutor executor = new TmsTestCaseReadOnlyCommandExecutor(
                mock(TestCaseRepository.class));
        java.lang.reflect.Method stop = TmsTestCaseReadOnlyCommandExecutor.class
                .getDeclaredMethod("isLookupStopToken", String.class);
        stop.setAccessible(true);
        for (String token : List.of("test", "case", "title", "name", "list", "all")) {
            assertThat(stop.invoke(executor, token)).isEqualTo(true);
        }
        assertThat(stop.invoke(executor, "payment")).isEqualTo(false);
        java.lang.reflect.Method stem = TmsTestCaseReadOnlyCommandExecutor.class
                .getDeclaredMethod("lookupStem", String.class);
        stem.setAccessible(true);
        assertThat(stem.invoke(executor, new Object[]{null})).isEqualTo("");
        assertThat(stem.invoke(executor, "card")).isEqualTo("card");
        assertThat(stem.invoke(executor, "payments")).isEqualTo("paym");
        java.lang.reflect.Method titles = TmsTestCaseReadOnlyCommandExecutor.class
                .getDeclaredMethod("titles", List.class);
        titles.setAccessible(true);
        assertThat(titles.invoke(executor, new Object[]{null})).isEqualTo(List.of());
    }

    @Test
    void clonesTestCaseThroughCloneServiceWithRequestedTitleAndContextUser() {
        CloneService cloneService = mock(CloneService.class);
        TmsTestCaseCloneCommandExecutor executor = new TmsTestCaseCloneCommandExecutor(cloneService);
        when(cloneService.cloneTestCase(any(CloneRequest.class), eq("user-7")))
                .thenReturn(Mono.just(new CloneResponse(TEST_CASE_ID, CLONED_ID, "JWT copy")));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(command(
                                DeterministicCommandIntent.CLONE,
                                "newTitle",
                                "JWT copy"
                        )))
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                new RequestIdentity("igor", "user-7", List.of(), List.of())
                        )))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.oldValue()).isEqualTo(String.valueOf(TEST_CASE_ID));
                    assertThat(result.newValue()).isEqualTo(String.valueOf(CLONED_ID));
                    assertThat(result.details()).containsEntry("clonedTitle", "JWT copy");
                })
                .verifyComplete();

        ArgumentCaptor<CloneRequest> requestCaptor = ArgumentCaptor.forClass(CloneRequest.class);
        verify(cloneService).cloneTestCase(requestCaptor.capture(), eq("user-7"));
        assertThat(requestCaptor.getValue().sourceTestCaseId()).isEqualTo(TEST_CASE_ID);
        assertThat(requestCaptor.getValue().newTitle()).isEqualTo("JWT copy");
        assertThat(requestCaptor.getValue().copyLabels()).isTrue();
        assertThat(requestCaptor.getValue().copyAttachments()).isTrue();
    }

    @Test
    void deletesTestCaseThroughCrudService() {
        TestCaseCrudService crudService = mock(TestCaseCrudService.class);
        TestCaseWorkflowService workflowService = mock(TestCaseWorkflowService.class);
        TmsTestCaseLifecycleCommandExecutor executor = new TmsTestCaseLifecycleCommandExecutor(crudService, workflowService);
        when(crudService.deleteTestCase(TEST_CASE_ID, "agent")).thenReturn(Mono.empty());

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(command(
                        DeterministicCommandIntent.DELETE,
                        "",
                        ""
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.oldValue()).isEqualTo(String.valueOf(TEST_CASE_ID));
                    assertThat(result.newValue()).isNull();
                    assertThat(result.details()).containsEntry("action", "delete");
                })
                .verifyComplete();

        verify(crudService).deleteTestCase(TEST_CASE_ID, "agent");
    }

    @Test
    void archivesTestCaseThroughWorkflowService() {
        TestCaseCrudService crudService = mock(TestCaseCrudService.class);
        TestCaseWorkflowService workflowService = mock(TestCaseWorkflowService.class);
        TmsTestCaseLifecycleCommandExecutor executor = new TmsTestCaseLifecycleCommandExecutor(crudService, workflowService);
        TestCase archived = mock(TestCase.class);
        when(archived.getStatus()).thenReturn(TestCaseStatus.ARCHIVED);
        when(workflowService.archive(TEST_CASE_ID, "agent")).thenReturn(Mono.just(archived));

        StepVerifier.create(executor.execute(new DeterministicCommandExecutionRequest(command(
                        DeterministicCommandIntent.ARCHIVE,
                        "",
                        ""
                ))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(DeterministicCommandExecutionStatus.EXECUTED);
                    assertThat(result.oldValue()).isNull();
                    assertThat(result.newValue()).isEqualTo("ARCHIVED");
                    assertThat(result.details()).containsEntry("action", "archive");
                    assertThat(result.details()).containsEntry("status", "ARCHIVED");
                })
                .verifyComplete();

        verify(workflowService).archive(TEST_CASE_ID, "agent");
    }

    private DeterministicCommandExtraction command(
            DeterministicCommandIntent intent,
            String field,
            String value
    ) {
        return new DeterministicCommandExtraction(
                DeterministicCommandDomain.TMS,
                intent,
                "testCase",
                String.valueOf(TEST_CASE_ID),
                field,
                value,
                risk(intent),
                risk(intent).confirmationRequired(),
                0.95d,
                "test",
                "test command",
                Map.of()
        );
    }

    private DeterministicCommandExtraction createCommand() {
        return new DeterministicCommandExtraction(
                DeterministicCommandDomain.TMS,
                DeterministicCommandIntent.CREATE,
                "testCase",
                String.valueOf(PROJECT_ID),
                "title",
                "Card payment smoke",
                DeterministicCommandRisk.MEDIUM,
                false,
                0.95d,
                "test",
                "create test case",
                Map.of(
                        "projectId", String.valueOf(PROJECT_ID),
                        "title", "Card payment smoke",
                        "description", "Successful card payment",
                        "type", "POSITIVE",
                        "priority", "MEDIUM",
                        "expectedResult", "Order is paid"
                )
        );
    }

    private DeterministicCommandExtraction createCommandWithSteps() {
        return new DeterministicCommandExtraction(
                DeterministicCommandDomain.TMS,
                DeterministicCommandIntent.CREATE,
                "testCase",
                String.valueOf(PROJECT_ID),
                "title",
                "Card payment smoke",
                DeterministicCommandRisk.MEDIUM,
                false,
                0.95d,
                "test",
                "create test case with steps",
                Map.of(
                        "projectId", String.valueOf(PROJECT_ID),
                        "title", "Card payment smoke",
                        "description", "Successful card payment",
                        "type", "POSITIVE",
                        "priority", "MEDIUM",
                        "expectedResult", "Order is paid",
                        "steps", List.of(
                                Map.of("order", 1, "action", "Open payment form"),
                                Map.of("order", 2, "action", "Enter valid card"),
                                Map.of("order", 3, "action", "Confirm payment")
                        )
                )
        );
    }

    private AgentRuntimeState runtimeState(UUID acceptedTurnId) {
        return runtimeState(acceptedTurnId, null);
    }

    private AgentRuntimeState runtimeState(
            UUID acceptedTurnId,
            List<UUID> knowledgePageIds
    ) {
        AgentRuntimeCorrelationIds correlation = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.BranchId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.TurnId(acceptedTurnId)
                ),
                new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                null,
                null
        );
        UniversalRequest request = knowledgePageIds == null
                ? null
                : new UniversalRequest(
                        "Create a test case",
                        UUID.randomUUID(),
                        null,
                        null,
                        List.of(),
                        null,
                        null,
                        null,
                        knowledgePageIds,
                        null,
                        null,
                        null,
                        InteractionMode.AGENT,
                        acceptedTurnId
                );
        return new AgentRuntimeState(
                request,
                new AgentContext(Map.of(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation)),
                null,
                List.of(),
                0
        );
    }

    private DeterministicCommandExtraction stepCommand(int stepOrder, String value) {
        return new DeterministicCommandExtraction(
                DeterministicCommandDomain.TMS,
                DeterministicCommandIntent.UPDATE_FIELD,
                "testCase",
                String.valueOf(TEST_CASE_ID),
                TmsTestCaseCommandFields.STEP_ACTION,
                value,
                DeterministicCommandRisk.LOW,
                false,
                0.95d,
                "test",
                "update test case step",
                Map.of("stepOrder", stepOrder)
        );
    }

    private DeterministicCommandExtraction stepExpectedResultCommand(int stepOrder, String value) {
        return new DeterministicCommandExtraction(
                DeterministicCommandDomain.TMS,
                DeterministicCommandIntent.UPDATE_FIELD,
                "testCase",
                String.valueOf(TEST_CASE_ID),
                TmsTestCaseCommandFields.STEP_EXPECTED_RESULT,
                value,
                DeterministicCommandRisk.LOW,
                false,
                0.95d,
                "test",
                "update test case step expected result",
                Map.of("stepOrder", stepOrder)
        );
    }

    private DeterministicCommandExtraction atomicPriorityAndExpectedResultCommand(
            String expectedResult
    ) {
        return new DeterministicCommandExtraction(
                DeterministicCommandDomain.TMS,
                DeterministicCommandIntent.UPDATE_FIELD,
                "testCase",
                TEST_CASE_ID.toString(),
                TmsTestCaseCommandFields.PRIORITY,
                "MEDIUM",
                DeterministicCommandRisk.LOW,
                false,
                0.99d,
                "test",
                "lower priority and update expected result",
                Map.of(
                        TmsDeterministicCommandParser.FIELD_UPDATES_METADATA,
                        Map.of(
                                TmsTestCaseCommandFields.PRIORITY, "MEDIUM",
                                TmsTestCaseCommandFields.EXPECTED_RESULT, expectedResult
                        )
                )
        );
    }

    private DeterministicCommandExtraction listCommand(int limit, String query, UUID projectId) {
        Map<String, Object> metadata = projectId == null
                ? Map.of("limit", limit, "query", query, "titlesOnly", true, "includeArchived", false)
                : Map.of("limit", limit, "query", query, "titlesOnly", true, "includeArchived", false,
                "projectId", String.valueOf(projectId));
        return new DeterministicCommandExtraction(
                DeterministicCommandDomain.TMS,
                DeterministicCommandIntent.LIST,
                "testCase",
                projectId == null ? "" : String.valueOf(projectId),
                "title",
                query,
                DeterministicCommandRisk.LOW,
                false,
                0.95d,
                "test",
                "list test case titles",
                metadata
        );
    }

    private TestCaseResponse testCaseResponse(String title) {
        return testCaseResponse(
                title,
                List.of(new TestCaseStep(1, "Successful card payment", null, "Order is paid"))
        );
    }

    private TestCaseResponse testCaseResponse(String title, List<TestCaseStep> steps) {
        return testCaseResponse(
                CREATED_ID,
                title,
                steps,
                Priority.MEDIUM,
                "Order is paid"
        );
    }

    private TestCaseResponse testCaseResponse(
            UUID id,
            String title,
            List<TestCaseStep> steps,
            Priority priority,
            String expectedResult
    ) {
        return new TestCaseResponse(
                id,
                PROJECT_ID,
                null,
                title,
                "Successful card payment",
                TestType.POSITIVE,
                priority,
                TestCaseStatus.DRAFT,
                "",
                steps,
                expectedResult,
                Map.of(),
                false,
                null,
                null,
                null,
                null,
                0,
                "user-7",
                null,
                "user-7",
                null,
                null,
                null
        );
    }

    private TestCase testCaseEntity(String title) {
        return TestCase.builder()
                .id(UUID.randomUUID())
                .projectId(PROJECT_ID)
                .title(title)
                .description(title)
                .expectedResult("Order is paid")
                .status(TestCaseStatus.DRAFT)
                .build();
    }

    private DeterministicCommandRisk risk(DeterministicCommandIntent intent) {
        return switch (intent) {
            case DELETE -> DeterministicCommandRisk.DANGEROUS;
            case ARCHIVE -> DeterministicCommandRisk.HIGH;
            default -> DeterministicCommandRisk.LOW;
        };
    }
}
