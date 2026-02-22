package com.example.ragollama.agent.knowledge.service;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.knowledge.domain.DocumentationAnalyzerAgent;
import com.example.ragollama.agent.knowledge.domain.KnowledgeToTestAgent;
import com.example.ragollama.agent.knowledge.model.ExtractedRequirement;
import com.example.ragollama.agent.testanalysis.model.TestCase;
import com.example.ragollama.knowledge.traceability.KnowledgeTraceabilityService;
import com.example.ragollama.testcases.application.service.TestCaseManagementService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Сервис для генерации тест-кейсов из документов Knowledge Base.
 * Оркестрирует процесс: извлечение требований → генерация тестов → создание связей.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class KnowledgeTestGenerationService {

    private final KnowledgeToTestAgent knowledgeToTestAgent;
    private final DocumentationAnalyzerAgent documentationAnalyzerAgent;
    private final TestCaseManagementService testCaseManagementService;
    private final KnowledgeTraceabilityService traceabilityService;

    /**
     * Генерирует тест-кейсы из документа Knowledge Base.
     *
     * @param knowledgePageId ID страницы Knowledge Base
     * @param documentContent содержимое документа
     * @param documentTitle   название документа
     * @param projectId       ID проекта
     * @param testTypes       типы тестов для генерации
     * @param count           количество тестов
     * @param userName        имя пользователя
     * @return результат генерации
     */
    @SuppressWarnings("unchecked")
    public Mono<GenerationResult> generateTestsFromKnowledge(
            UUID knowledgePageId,
            String documentContent,
            String documentTitle,
            UUID projectId,
            List<String> testTypes,
            int count,
            String userName
    ) {
        log.info("Генерация тестов из документа '{}' для проекта {}", documentTitle, projectId);

        // Шаг 1: Анализ документации (опционально)
        Mono<List<ExtractedRequirement>> requirementsMono = analyzeDocument(documentContent, documentTitle);

        // Шаг 2: Генерация тестов
        Mono<List<TestCase>> testsMono = generateTestCases(
                documentContent, documentTitle, testTypes, count
        );

        // Шаг 3: Объединение результатов и сохранение
        return Mono.zip(requirementsMono, testsMono)
                .flatMap(tuple -> {
                    List<ExtractedRequirement> requirements = tuple.getT1();
                    List<TestCase> testCases = tuple.getT2();

                    // Создаем источник
                    return createSourceAndSaveTests(
                            projectId, knowledgePageId, documentTitle,
                            documentContent, testCases, userName
                    );
                });
    }

    /**
     * Анализирует документацию и извлекает требования.
     */
    private Mono<List<ExtractedRequirement>> analyzeDocument(
            String documentContent,
            String documentTitle
    ) {
        AgentContext context = new AgentContext(Map.of(
                DocumentationAnalyzerAgent.DOCUMENT_CONTENT_KEY, documentContent,
                DocumentationAnalyzerAgent.DOCUMENT_TITLE_KEY, documentTitle,
                DocumentationAnalyzerAgent.ANALYSIS_TYPE_KEY, "FULL"
        ));

        return documentationAnalyzerAgent.execute(context)
                .map(result -> {
                    if (result.status() == AgentResult.Status.SUCCESS) {
                        @SuppressWarnings("unchecked")
                        List<ExtractedRequirement> requirements =
                                (List<ExtractedRequirement>) result.details().get("requirements");
                        return requirements;
                    }
                    log.warn("Анализ документации не удался: {}", result.summary());
                    return List.<ExtractedRequirement>of();
                })
                .onErrorResume(e -> {
                    log.warn("Ошибка анализа документации: {}", e.getMessage());
                    return Mono.just(List.of());
                });
    }

    /**
     * Генерирует тест-кейсы из документа.
     */
    @SuppressWarnings("unchecked")
    private Mono<List<TestCase>> generateTestCases(
            String documentContent,
            String documentTitle,
            List<String> testTypes,
            int count
    ) {
        AgentContext context = new AgentContext(Map.of(
                KnowledgeToTestAgent.DOCUMENT_CONTENT_KEY, documentContent,
                KnowledgeToTestAgent.DOCUMENT_TITLE_KEY, documentTitle,
                KnowledgeToTestAgent.TEST_TYPES_KEY, testTypes,
                KnowledgeToTestAgent.COUNT_KEY, count
        ));

        return knowledgeToTestAgent.execute(context)
                .map(result -> {
                    if (result.status() == AgentResult.Status.FAILURE) {
                        throw new RuntimeException("Ошибка генерации тестов: " + result.summary());
                    }
                    return (List<TestCase>) result.details().get("testCases");
                });
    }

    /**
     * Создает источник и сохраняет тест-кейсы.
     */
    private Mono<GenerationResult> createSourceAndSaveTests(
            UUID projectId,
            UUID knowledgePageId,
            String documentTitle,
            String documentContent,
            List<TestCase> testCases,
            String userName
    ) {
        // Создаем источник в проекте
        return testCaseManagementService.importFromFile(
                        projectId,
                        documentTitle,
                        documentContent,
                        documentContent.hashCode() + "",
                        userName
                )
                .flatMap(sourceResponse -> {
                    // Создаем связь с Knowledge Base
                    Mono<Void> linkMono = knowledgePageId != null
                            ? traceabilityService.linkSourceToKnowledgePage(sourceResponse.id(), knowledgePageId, userName).then()
                            : Mono.empty();

                    return linkMono.thenReturn(new GenerationResult(
                            sourceResponse.id(),
                            testCases.size(),
                            testCases,
                            documentTitle,
                            knowledgePageId
                    ));
                });
    }

    /**
     * Результат генерации тестов.
     */
    public record GenerationResult(
            UUID sourceId,
            int testCount,
            List<TestCase> testCases,
            String sourceDocument,
            UUID knowledgePageId
    ) {
    }
}
