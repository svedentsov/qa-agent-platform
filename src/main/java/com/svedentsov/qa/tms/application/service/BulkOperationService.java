package com.svedentsov.qa.tms.application.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.tms.agent.support.TestCaseParsingUtil;
import com.svedentsov.qa.tms.api.dto.BulkOperationDto.BulkOperationError;
import com.svedentsov.qa.tms.api.dto.BulkOperationDto.BulkOperationRequest;
import com.svedentsov.qa.tms.api.dto.BulkOperationDto.BulkOperationResponse;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseBulkOperation;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseBulkOperationRepository;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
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

    private static final TypeReference<List<BulkOperationError>> BULK_OPERATION_ERROR_TYPE =
            new TypeReference<>() {
            };

    private record ProcessedBulkItem(UUID testCaseId, boolean success, String error) {
    }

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
        return Flux.fromIterable(java.util.Arrays.asList(operation.getTargetIds()))
                .flatMap(testCaseId -> processSingleBulkItem(testCaseId, operation.getOperationType(), config))
                .collectList()
                .flatMap(results -> {
                    int successCount = (int) results.stream().filter(ProcessedBulkItem::success).count();
                    int errorCount = results.size() - successCount;
                    List<BulkOperationError> errors = results.stream()
                            .filter(result -> !result.success())
                            .map(result -> new BulkOperationError(result.testCaseId(), result.error()))
                            .toList();

                    operation.setProcessedCount(results.size());
                    operation.setSuccessCount(successCount);
                    operation.setErrorCount(errorCount);
                    operation.setErrorDetails(toJson(errors));
                    operation.setStatus(errorCount == 0 ? TestCaseBulkOperation.Status.COMPLETED : TestCaseBulkOperation.Status.FAILED);
                    operation.setCompletedAt(OffsetDateTime.now());

                    return bulkOperationRepository.save(operation);
                })
                .onErrorResume(e -> {
                    operation.setStatus(TestCaseBulkOperation.Status.FAILED);
                    operation.setCompletedAt(OffsetDateTime.now());
                    return bulkOperationRepository.save(operation);
                });
    }

    private Mono<ProcessedBulkItem> processSingleBulkItem(
            UUID testCaseId,
            TestCaseBulkOperation.OperationType operationType,
            Map<String, Object> config
    ) {
        return testCaseRepository.findById(testCaseId)
                .flatMap(testCase -> {
                    try {
                        switch (operationType) {
                            case STATUS_CHANGE -> {
                                testCase.setStatus(TestCaseParsingUtil.parseTestStatus(configValueToString(config, "status")));
                                return testCaseRepository.save(testCase)
                                        .thenReturn(new ProcessedBulkItem(testCaseId, true, null));
                            }
                            case PRIORITY_CHANGE -> {
                                testCase.setPriority(TestCaseParsingUtil.parsePriorityStrict(configValueToString(config, "priority")));
                                return testCaseRepository.save(testCase)
                                        .thenReturn(new ProcessedBulkItem(testCaseId, true, null));
                            }
                            case TYPE_CHANGE -> {
                                testCase.setType(TestCaseParsingUtil.parseTestTypeStrict(configValueToString(config, "type")));
                                return testCaseRepository.save(testCase)
                                        .thenReturn(new ProcessedBulkItem(testCaseId, true, null));
                            }
                            case DELETE -> {
                                return testCaseRepository.delete(testCase)
                                        .thenReturn(new ProcessedBulkItem(testCaseId, true, null));
                            }
                            case ARCHIVE -> {
                                testCase.setStatus(TestCaseStatus.ARCHIVED);
                                return testCaseRepository.save(testCase)
                                        .thenReturn(new ProcessedBulkItem(testCaseId, true, null));
                            }
                            case RESTORE -> {
                                testCase.setStatus(TestCaseStatus.ACTIVE);
                                return testCaseRepository.save(testCase)
                                        .thenReturn(new ProcessedBulkItem(testCaseId, true, null));
                            }
                            default -> {
                                return Mono.just(new ProcessedBulkItem(
                                        testCaseId,
                                        false,
                                        "Unsupported bulk operation type: " + operationType
                                ));
                            }
                        }
                    } catch (Exception e) {
                        log.error("Error processing bulk operation for test case {}", testCaseId, e);
                        return Mono.just(new ProcessedBulkItem(testCaseId, false, e.getMessage()));
                    }
                })
                .defaultIfEmpty(new ProcessedBulkItem(
                        testCaseId,
                        false,
                        String.format("Test case with id %s not found", testCaseId)
                ))
                .onErrorResume(e -> Mono.just(new ProcessedBulkItem(testCaseId, false, e.getMessage())));
    }

    private String configValueToString(Map<String, Object> config, String key) {
        Object value = config != null ? config.get(key) : null;
        return value != null ? value.toString() : null;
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
                parseErrorDetails(operation.getErrorDetails()),
                operation.getCreatedAt(),
                operation.getCompletedAt()
        );
    }

    private Json toJson(List<BulkOperationError> errors) {
        if (errors == null || errors.isEmpty()) {
            return null;
        }

        try {
            return Json.of(objectMapper.writeValueAsString(errors));
        } catch (JsonProcessingException e) {
            throw new RuntimeException("Failed to serialize bulk operation errors", e);
        }
    }

    private List<BulkOperationError> parseErrorDetails(Json errorDetails) {
        if (errorDetails == null) {
            return List.of();
        }

        try {
            return objectMapper.readValue(errorDetails.asString(), BULK_OPERATION_ERROR_TYPE);
        } catch (JsonProcessingException e) {
            log.warn("Failed to parse bulk operation error details: {}", e.getMessage());
            return List.of();
        }
    }
}
