package com.svedentsov.qa.tms.application.service;

import com.svedentsov.qa.tms.api.dto.QuickEditDto.QuickEditRequest;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CloneServiceTest {

    @Mock
    private TestCaseRepository testCaseRepository;

    private CloneService cloneService;

    @BeforeEach
    void setUp() {
        cloneService = new CloneService(testCaseRepository);
    }

    @Test
    void shouldRejectUnknownStatusInQuickEdit() {
        UUID testCaseId = UUID.randomUUID();

        when(testCaseRepository.findById(testCaseId)).thenReturn(Mono.just(
                TestCase.builder()
                        .id(testCaseId)
                        .status(TestCaseStatus.DRAFT)
                        .build()
        ));

        StepVerifier.create(cloneService.quickEdit(
                        new QuickEditRequest(testCaseId, "status", "UNKNOWN_STATUS"),
                        "qa-user"))
                .expectError(IllegalArgumentException.class)
                .verify();
    }

    @Test
    void shouldRejectNullStatusValueInQuickEdit() {
        UUID testCaseId = UUID.randomUUID();

        when(testCaseRepository.findById(testCaseId)).thenReturn(Mono.just(
                TestCase.builder()
                        .id(testCaseId)
                        .status(TestCaseStatus.DRAFT)
                        .build()
        ));

        StepVerifier.create(cloneService.quickEdit(
                        new QuickEditRequest(testCaseId, "status", null),
                        "qa-user"))
                .expectError(IllegalArgumentException.class)
                .verify();
    }

    @Test
    void shouldRejectUnknownFieldInQuickEdit() {
        UUID testCaseId = UUID.randomUUID();

        when(testCaseRepository.findById(testCaseId)).thenReturn(Mono.just(
                TestCase.builder()
                        .id(testCaseId)
                        .build()
        ));

        StepVerifier.create(cloneService.quickEdit(
                        new QuickEditRequest(testCaseId, "unexpectedField", "new value"),
                        "qa-user"))
                .expectError(IllegalArgumentException.class)
                .verify();
    }

    @Test
    void shouldRejectNullFieldInQuickEdit() {
        UUID testCaseId = UUID.randomUUID();

        when(testCaseRepository.findById(testCaseId)).thenReturn(Mono.just(
                TestCase.builder()
                        .id(testCaseId)
                        .status(TestCaseStatus.DRAFT)
                        .build()
        ));

        StepVerifier.create(cloneService.quickEdit(
                        new QuickEditRequest(testCaseId, null, "new value"),
                        "qa-user"))
                .expectError(IllegalArgumentException.class)
                .verify();
    }

    @Test
    void shouldRejectNullPriorityValueInQuickEdit() {
        UUID testCaseId = UUID.randomUUID();

        when(testCaseRepository.findById(testCaseId)).thenReturn(Mono.just(
                TestCase.builder()
                        .id(testCaseId)
                        .priority(Priority.MEDIUM)
                        .build()
        ));

        StepVerifier.create(cloneService.quickEdit(
                        new QuickEditRequest(testCaseId, "priority", null),
                        "qa-user"))
                .expectError(IllegalArgumentException.class)
                .verify();
    }

    @Test
    void shouldAllowNullDescriptionValueInQuickEdit() {
        UUID testCaseId = UUID.randomUUID();

        when(testCaseRepository.findById(testCaseId)).thenReturn(Mono.just(
                TestCase.builder()
                        .id(testCaseId)
                        .description("old description")
                        .build()
        ));
        when(testCaseRepository.save(any(TestCase.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(cloneService.quickEdit(
                        new QuickEditRequest(testCaseId, "description", null),
                        "qa-user"))
                .assertNext(response -> {
                })
                .verifyComplete();
    }

    @Test
    void shouldAcceptExpectedResultAliasInQuickEdit() {
        UUID testCaseId = UUID.randomUUID();

        when(testCaseRepository.findById(testCaseId)).thenReturn(Mono.just(
                TestCase.builder()
                        .id(testCaseId)
                        .expectedResult("old expected")
                        .build()
        ));
        when(testCaseRepository.save(any(TestCase.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(cloneService.quickEdit(
                        new QuickEditRequest(testCaseId, "expected_result", "new expected"),
                        "qa-user"))
                .assertNext(response -> {
                    assertEquals("expectedresult", response.field());
                    assertEquals("old expected", response.oldValue());
                    assertEquals("new expected", response.newValue());
                })
                .verifyComplete();
    }

    @Test
    void shouldConvertNonStringQuickEditValueToString() {
        UUID testCaseId = UUID.randomUUID();

        when(testCaseRepository.findById(testCaseId)).thenReturn(Mono.just(
                TestCase.builder()
                        .id(testCaseId)
                        .expectedResult("old expected")
                        .build()
        ));
        when(testCaseRepository.save(any(TestCase.class))).thenAnswer(invocation -> {
            TestCase updated = invocation.getArgument(0);
            assertEquals("123", updated.getExpectedResult());
            return Mono.just(updated);
        });

        StepVerifier.create(cloneService.quickEdit(
                        new QuickEditRequest(testCaseId, "expected-result", 123),
                        "qa-user"))
                .assertNext(response -> assertEquals(123, response.newValue()))
                .verifyComplete();
    }
}
