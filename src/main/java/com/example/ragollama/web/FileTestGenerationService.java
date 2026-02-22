package com.example.ragollama.web;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.testanalysis.domain.TestCaseGeneratorAgent;
import com.example.ragollama.agent.testanalysis.model.TestCase;
import com.example.ragollama.ingestion.ContentExtractionService;
import com.example.ragollama.knowledge.traceability.KnowledgeTraceabilityService;
import com.example.ragollama.shared.exception.ResourceNotFoundException;
import com.example.ragollama.testcases.api.dto.SourceResponse;
import com.example.ragollama.testcases.application.service.TestCaseManagementService;
import com.example.ragollama.web.dto.GeneratedTestCaseResponse;
import com.example.ragollama.web.dto.GenerateTestsFromFileRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Сервис для генерации тест-кейсов из загруженных файлов.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class FileTestGenerationService {

    private final FileMetadataRepository fileMetadataRepository;
    private final ContentExtractionService contentExtractionService;
    private final TestCaseGeneratorAgent testCaseGeneratorAgent;
    private final TestCaseManagementService managementService;
    private final KnowledgeTraceabilityService traceabilityService;

    /**
     * Генерирует тест-кейсы из содержимого загруженного файла.
     *
     * @param request запрос на генерацию тестов
     * @param userName имя пользователя
     * @return ответ с результатами генерации
     */
    @Transactional
    public Mono<GeneratedTestCaseResponse> generateTestsFromFile(
            GenerateTestsFromFileRequest request,
            String userName
    ) {
        log.info("Генерация тестов из файла {} для проекта {}", request.fileId(), request.projectId());

        return fileMetadataRepository.findById(request.fileId())
                .switchIfEmpty(Mono.error(new ResourceNotFoundException(
                        "Файл с ID " + request.fileId() + " не найден.")))
                .flatMap(metadata -> {
                    // Проверка прав доступа
                    if (!metadata.getUserName().equals(userName)) {
                        return Mono.error(new RuntimeException("Доступ запрещен."));
                    }

                    // Извлечение содержимого файла
                    return Mono.fromCallable(() ->
                                    contentExtractionService.extractContent(
                                            Path.of(metadata.getFilePath()),
                                            metadata.getMimeType()
                                    )
                            )
                            .flatMap(content -> {
                                // Создаем источник в проекте
                                String contentHash = Base64.getEncoder()
                                        .encodeToString(content.getBytes())
                                        .substring(0, 64);

                                return managementService.importFromFile(
                                                request.projectId(),
                                                metadata.getFileName(),
                                                content,
                                                contentHash,
                                                userName
                                        )
                                        .flatMap(sourceResponse -> {
                                            // Создаем связь с базой знаний, если указан knowledgePageId
                                            if (request.knowledgePageId() != null) {
                                                return traceabilityService.linkSourceToKnowledgePage(
                                                                sourceResponse.id(),
                                                                request.knowledgePageId(),
                                                                userName
                                                        )
                                                        .thenReturn(sourceResponse);
                                            }
                                            return Mono.just(sourceResponse);
                                        })
                                        .flatMap(sourceResponse -> 
                                                generateTestCases(content, request, sourceResponse, metadata.getFileName())
                                        );
                            });
                });
    }

    /**
     * Генерирует тест-кейсы с помощью агента.
     */
    @SuppressWarnings("unchecked")
    private Mono<GeneratedTestCaseResponse> generateTestCases(
            String content,
            GenerateTestsFromFileRequest request,
            SourceResponse sourceResponse,
            String fileName
    ) {
        // Подготовка контекста для агента
        AgentContext context = new AgentContext(Map.of(
                TestCaseGeneratorAgent.REQUIREMENTS_KEY, content,
                TestCaseGeneratorAgent.TEST_TYPES_KEY, request.testTypes(),
                TestCaseGeneratorAgent.COUNT_KEY, request.count(),
                TestCaseGeneratorAgent.CONTEXT_KEY, request.additionalContext() != null 
                        ? request.additionalContext() : ""
        ));

        return testCaseGeneratorAgent.execute(context)
                .map(result -> {
                    if (result.status() == AgentResult.Status.FAILURE) {
                        throw new RuntimeException("Ошибка генерации тест-кейсов: " + result.summary());
                    }

                    List<TestCase> testCases = (List<TestCase>) result.details().get("testCases");
                    long positiveCount = (Long) result.details().getOrDefault("positiveCount", 0L);
                    long negativeCount = (Long) result.details().getOrDefault("negativeCount", 0L);
                    long edgeCaseCount = (Long) result.details().getOrDefault("edgeCaseCount", 0L);

                    // Конвертация в DTO
                    List<GeneratedTestCaseResponse.GeneratedTestCase> generatedTestCases = testCases.stream()
                            .map(tc -> new GeneratedTestCaseResponse.GeneratedTestCase(
                                    tc.title(),
                                    tc.title(), // description = title, так как в TestCase нет description
                                    tc.type(),
                                    tc.steps(),
                                    tc.expectedResult(),
                                    "MEDIUM" // приоритет по умолчанию
                            ))
                            .toList();

                    log.info("Сгенерировано {} тест-кейсов из файла {}", testCases.size(), fileName);

                    return new GeneratedTestCaseResponse(
                            sourceResponse.id(),
                            null, // draftId будет создан позже при необходимости
                            fileName,
                            generatedTestCases,
                            testCases.size(),
                            positiveCount,
                            negativeCount,
                            edgeCaseCount
                    );
                });
    }
}
