package com.svedentsov.qa.tms.application.service;

import com.svedentsov.qa.tms.domain.testplan.repository.TestPlanItemRepository;
import com.svedentsov.qa.tms.domain.testrun.entity.TestRunResult;
import com.svedentsov.qa.tms.domain.testrun.repository.TestRunRepository;
import com.svedentsov.qa.tms.domain.testrun.repository.TestRunResultRepository;
import com.svedentsov.qa.tms.domain.testrun.entity.TestRun;
import com.svedentsov.qa.tms.domain.testrun.entity.TestRunResult.ResultStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TestRunServiceTest {

    @Mock
    private TestRunRepository runRepository;

    @Mock
    private TestRunResultRepository resultRepository;

    @Mock
    private TestPlanItemRepository planItemRepository;

    private TestRunService testRunService;

    @BeforeEach
    void setUp() {
        testRunService = new TestRunService(runRepository, resultRepository, planItemRepository);
    }

    @Test
    void shouldRejectNullStatusOnExecuteTest() {
        UUID runId = UUID.randomUUID();
        UUID testCaseId = UUID.randomUUID();

        StepVerifier.create(testRunService.executeTest(runId, testCaseId, null, "ok", "notes", "qa-user"))
                .expectErrorSatisfies(throwable -> {
                    assertTrue(throwable instanceof IllegalArgumentException);
                    assertEquals("Execution status is required", throwable.getMessage());
                    assertNotNull(throwable.getMessage());
                })
                .verify();
    }

    @Test
    void shouldRejectNotRunStatusOnExecuteTest() {
        UUID runId = UUID.randomUUID();
        UUID testCaseId = UUID.randomUUID();

        StepVerifier.create(testRunService.executeTest(runId, testCaseId, ResultStatus.NOT_RUN, "ok", "notes", "qa-user"))
                .expectErrorSatisfies(throwable -> assertEquals("Execution status NOT_RUN is not allowed", throwable.getMessage()))
                .verify();
    }

    @Test
    void shouldRejectFailedStatusWithoutActualResult() {
        UUID runId = UUID.randomUUID();
        UUID testCaseId = UUID.randomUUID();

        StepVerifier.create(testRunService.executeTest(
                        runId,
                        testCaseId,
                        ResultStatus.FAILED,
                        "  ",
                        "notes",
                        "qa-user"
                ))
                .expectErrorSatisfies(throwable ->
                        assertTrue(throwable.getMessage().contains("Execution actualResult is required for status FAILED")))
                .verify();
    }

    @Test
    void shouldNotSaveWhenExecutionIsUnchanged() {
        UUID runId = UUID.randomUUID();
        UUID testCaseId = UUID.randomUUID();
        TestRunResult existing = TestRunResult.builder()
                .id(UUID.randomUUID())
                .testRunId(runId)
                .testCaseId(testCaseId)
                .status(ResultStatus.PASSED)
                .actualResult("ok")
                .comments("notes")
                .build();

        when(resultRepository.findByTestRunIdAndTestCaseId(runId, testCaseId)).thenReturn(Mono.just(existing));

        StepVerifier.create(testRunService.executeTest(runId, testCaseId, ResultStatus.PASSED, "ok", "notes", "qa-user"))
                .assertNext(result -> assertEquals("ok", result.getActualResult()))
                .verifyComplete();

        verify(resultRepository, never()).save(ArgumentMatchers.any(TestRunResult.class));
    }

    @Test
    void shouldCreateRunWithPlanResults() {
        UUID runId = UUID.randomUUID();
        TestRun run = TestRun.builder()
                .id(runId)
                .name("regression")
                .planId(UUID.randomUUID())
                .build();

        when(runRepository.save(run)).thenReturn(Mono.just(run));
        when(planItemRepository.findAllByPlanIdAndIsEnabledTrueOrderBySortOrderAsc(run.getPlanId())).thenReturn(
                reactor.core.publisher.Flux.empty()
        );

        StepVerifier.create(testRunService.createRun(run))
                .assertNext(created -> assertEquals(runId, created.getId()))
                .verifyComplete();
    }
}
