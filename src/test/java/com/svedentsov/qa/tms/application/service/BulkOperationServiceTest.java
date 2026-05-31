package com.svedentsov.qa.tms.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.tms.api.dto.BulkOperationDto.BulkOperationRequest;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseBulkOperation;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseBulkOperationRepository;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BulkOperationServiceTest {

    @Mock
    private TestCaseBulkOperationRepository bulkOperationRepository;

    @Mock
    private TestCaseRepository testCaseRepository;

    private BulkOperationService bulkOperationService;

    @BeforeEach
    void setUp() {
        bulkOperationService = new BulkOperationService(bulkOperationRepository, testCaseRepository, new ObjectMapper());
    }

    @Test
    void shouldMarkBulkOperationAsFailedWhenAnyItemFails() {
        UUID projectId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();

        when(testCaseRepository.findById(targetId)).thenReturn(Mono.empty());
        when(bulkOperationRepository.save(any(TestCaseBulkOperation.class))).thenAnswer(invocation -> {
            TestCaseBulkOperation op = invocation.getArgument(0);
            return Mono.just(op);
        });

        BulkOperationRequest request = new BulkOperationRequest(
                TestCaseBulkOperation.OperationType.ARCHIVE,
                List.of(targetId),
                Map.of()
        );

        StepVerifier.create(bulkOperationService.executeBulkOperation(projectId, request, "qa-user"))
                .assertNext(response -> {
                    assertEquals(TestCaseBulkOperation.Status.FAILED, response.status());
                    assertEquals(1, response.processedCount());
                    assertEquals(0, response.successCount());
                    assertEquals(1, response.errorCount());
                    assertEquals(1, response.errors().size());
                    assertEquals(targetId, response.errors().get(0).testCaseId());
                    assertEquals("Test case with id " + targetId + " not found", response.errors().get(0).error());
                })
                .verifyComplete();
    }

    @Test
    void shouldMarkBulkOperationAsFailedWithPartialSuccess() {
        UUID projectId = UUID.randomUUID();
        UUID successCaseId = UUID.randomUUID();
        UUID failedCaseId = UUID.randomUUID();

        when(testCaseRepository.findById(successCaseId)).thenReturn(Mono.just(
                TestCase.builder()
                        .id(successCaseId)
                        .build()
        ));
        when(testCaseRepository.findById(failedCaseId)).thenReturn(Mono.empty());
        when(testCaseRepository.save(any(TestCase.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(bulkOperationRepository.save(any(TestCaseBulkOperation.class))).thenAnswer(invocation -> {
            TestCaseBulkOperation op = invocation.getArgument(0);
            return Mono.just(op);
        });

        BulkOperationRequest request = new BulkOperationRequest(
                TestCaseBulkOperation.OperationType.ARCHIVE,
                List.of(successCaseId, failedCaseId),
                Map.of()
        );

        StepVerifier.create(bulkOperationService.executeBulkOperation(projectId, request, "qa-user"))
                .assertNext(response -> {
                    assertEquals(TestCaseBulkOperation.Status.FAILED, response.status());
                    assertEquals(2, response.processedCount());
                    assertEquals(1, response.successCount());
                    assertEquals(1, response.errorCount());
                    assertEquals(1, response.errors().size());
                    assertEquals(failedCaseId, response.errors().get(0).testCaseId());
                })
                .verifyComplete();
    }

    @Test
    void shouldFailBulkOperationWithInvalidStatusConfig() {
        UUID projectId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();

        when(testCaseRepository.findById(targetId)).thenReturn(Mono.just(
                TestCase.builder()
                        .id(targetId)
                        .build()
        ));
        when(bulkOperationRepository.save(any(TestCaseBulkOperation.class))).thenAnswer(invocation -> {
            TestCaseBulkOperation op = invocation.getArgument(0);
            return Mono.just(op);
        });

        BulkOperationRequest request = new BulkOperationRequest(
                TestCaseBulkOperation.OperationType.STATUS_CHANGE,
                List.of(targetId),
                Map.of("status", "INVALID")
        );

        StepVerifier.create(bulkOperationService.executeBulkOperation(projectId, request, "qa-user"))
                .assertNext(response -> {
                    assertEquals(TestCaseBulkOperation.Status.FAILED, response.status());
                    assertEquals(1, response.processedCount());
                    assertEquals(0, response.successCount());
                    assertEquals(1, response.errorCount());
                    assertEquals(1, response.errors().size());
                    assertEquals("Invalid status value: INVALID", response.errors().get(0).error());
                })
                .verifyComplete();
    }
}
