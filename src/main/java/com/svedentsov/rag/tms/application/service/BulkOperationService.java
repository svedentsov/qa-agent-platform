package com.svedentsov.rag.tms.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.tms.agent.support.TestCaseParsingUtil;
import com.svedentsov.rag.tms.api.dto.BulkOperationDto.BulkOperationRequest;
import com.svedentsov.rag.tms.api.dto.BulkOperationDto.BulkOperationResponse;
import com.svedentsov.rag.tms.domain.integration.entity.TestCaseBulkOperation;
import com.svedentsov.rag.tms.domain.integration.repository.TestCaseBulkOperationRepository;
import com.svedentsov.rag.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.rag.tms.domain.testcase.repository.TestCaseRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Сервис для массовых операций над тест-кейсами.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BulkOperationService {

    private final TestCaseBulkOperationRepository bulkOperationRepository;
    private final TestCaseRepository testCaseRepository;
    private final ObjectMapper objectMapper;

    @Transactional
    public Mono<BulkOperationResponse> executeBulkOperation(
            UUID projectId,
            BulkOperationRequest request,
            String userId
    ) {
        try {
            Json configJson = Json.of(objectMapper.writeValueAsString(request.operationConfig()));
            TestCaseBulkOperation operation = TestCaseBulkOperation.builder()
                    .projectId(projectId)
                    .userId(userId)
                    .operationType(request.operationType())
                    .targetIds(request.targetIds().toArray(new UUID[0]))
                    .operationConfig(configJson)
                    .totalCount(request.targetIds().size())
                    .status(TestCaseBulkOperation.Status.PROCESSING)
                    .startedAt(OffsetDateTime.now())
                    .build();

            return bulkOperationRepository.save(operation)
                    .flatMap(op -> executeBulkOperationInternal(op, request.operationConfig()))
                    .map(this::toBulkOperationResponse);
        } catch (Exception e) {
            return Mono.error(e);
        }
    }

    private Mono<TestCaseBulkOperation> executeBulkOperationInternal(
            TestCaseBulkOperation operation,
            Map<String, Object> config
    ) {
        List<UUID> targetIds = Arrays.asList(operation.getTargetIds());
        String userId = operation.getUserId();

        return Flux.fromIterable(targetIds)
                .flatMap(testCaseId -> processSingleBulkItem(testCaseId, operation.getOperationType(), config, userId))
                .collectList()
                .flatMap(results -> {
                    int successCount = (int) results.stream().filter(r -> r).count();
                    int errorCount = results.size() - successCount;

                    operation.setProcessedCount(results.size());
                    operation.setSuccessCount(successCount);
                    operation.setErrorCount(errorCount);
                    operation.setStatus(errorCount == 0 ? TestCaseBulkOperation.Status.COMPLETED : TestCaseBulkOperation.Status.COMPLETED);
                    operation.setCompletedAt(OffsetDateTime.now());

                    return bulkOperationRepository.save(operation);
                })
                .onErrorResume(e -> {
                    operation.setStatus(TestCaseBulkOperation.Status.FAILED);
                    operation.setCompletedAt(OffsetDateTime.now());
                    return bulkOperationRepository.save(operation);
                });
    }

    private Mono<Boolean> processSingleBulkItem(
            UUID testCaseId,
            TestCaseBulkOperation.OperationType operationType,
            Map<String, Object> config,
            String userId
    ) {
        return testCaseRepository.findById(testCaseId)
                .flatMap(testCase -> {
                    try {
                        switch (operationType) {
                            case STATUS_CHANGE:
                                testCase.setStatus(TestCaseStatus.valueOf((String) config.get("status")));
                                break;
                            case PRIORITY_CHANGE:
                                testCase.setPriority(TestCaseParsingUtil.parsePriority((String) config.get("priority")));
                                break;
                            case TYPE_CHANGE:
                                testCase.setType(TestCaseParsingUtil.parseTestType((String) config.get("type")));
                                break;
                            case DELETE:
                                return testCaseRepository.delete(testCase)
                                        .thenReturn(true);
                            case ARCHIVE:
                                testCase.setStatus(TestCaseStatus.ARCHIVED);
                                break;
                            case RESTORE:
                                testCase.setStatus(TestCaseStatus.ACTIVE);
                                break;
                            default:
                                return Mono.just(false);
                        }
                        return testCaseRepository.save(testCase)
                                .thenReturn(true);
                    } catch (Exception e) {
                        log.error("Error processing bulk operation for test case {}", testCaseId, e);
                        return Mono.just(false);
                    }
                })
                .defaultIfEmpty(false);
    }

    public Mono<BulkOperationResponse> getOperationStatus(UUID operationId) {
        return bulkOperationRepository.findById(operationId)
                .map(this::toBulkOperationResponse);
    }

    public Flux<BulkOperationResponse> getOperationHistory(UUID projectId) {
        return bulkOperationRepository.findByProjectIdOrderByCreatedAtDesc(projectId)
                .map(this::toBulkOperationResponse);
    }

    private BulkOperationResponse toBulkOperationResponse(TestCaseBulkOperation operation) {
        return new BulkOperationResponse(
                operation.getId(),
                operation.getProjectId(),
                operation.getUserId(),
                operation.getOperationType(),
                operation.getTotalCount(),
                operation.getProcessedCount(),
                operation.getSuccessCount(),
                operation.getErrorCount(),
                operation.getStatus(),
                List.of(),
                operation.getCreatedAt(),
                operation.getCompletedAt()
        );
    }
}