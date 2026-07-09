package com.svedentsov.qa.agent.testanalysis.api;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.buganalysis.api.dto.BugReportAssistanceRequest;
import com.svedentsov.qa.agent.testanalysis.api.dto.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;

@RestController
@RequestMapping("/api/v1/agents/tests")
@RequiredArgsConstructor
@Tag(name = "Test Analysis & Generation Agents", description = "API для анализа и генерации артефактов тестирования")
public class TestAnalysisController {

    private final AgentPipelineExecutionService orchestratorService;

    @PostMapping("/detect-flaky")
    @Operation(summary = "Обнаружить 'плавающие' тесты")
    public Mono<List<AgentResult>> detectFlakyTests(@Valid @RequestBody FlakyTestAnalysisRequest request) {
        AgentContext context = request.toAgentContext();
        return orchestratorService.runPipeline("flaky-test-detection-pipeline", context);
    }

    @PostMapping("/analyze-root-cause")
    @Operation(summary = "Проанализировать первопричину падения тестов (RCA)")
    public Mono<List<AgentResult>> analyzeRootCause(@Valid @RequestBody RootCauseAnalysisRequest request) {
        return orchestratorService.runPipeline("root-cause-analysis-pipeline", request.toAgentContext());
    }

    @PostMapping("/generate-test-cases")
    @Operation(summary = "Сгенерировать тест-кейсы из требований (текст)")
    public Mono<List<AgentResult>> generateTestCases(@Valid @RequestBody TestCaseGenerationRequest request) {
        return orchestratorService.runPipeline("test-case-generation-pipeline", request.toAgentContext());
    }

    @PostMapping("/generate-enhanced")
    @Operation(summary = "Сгенерировать тест-кейсы с AI-ревью и проверкой дубликатов")
    public Mono<List<AgentResult>> generateEnhancedTestCases(@Valid @RequestBody EnhancedTestCaseGenerationRequest request) {
        return orchestratorService.runPipeline("enhanced-test-case-generation-pipeline", request.toAgentContext());
    }

    @PostMapping("/review")
    @Operation(summary = "Выполнить AI-ревью тест-кейса")
    public Mono<List<AgentResult>> reviewTestCase(@Valid @RequestBody TestCaseReviewRequest request) {
        return orchestratorService.runPipeline("test-case-reviewer", request.toAgentContext());
    }

    @PostMapping("/find-similar")
    @Operation(summary = "Найти похожие тест-кейсы")
    public Mono<List<AgentResult>> findSimilarTestCases(@Valid @RequestBody TestCaseSimilarityRequest request) {
        return orchestratorService.runPipeline("test-case-similarity", request.toAgentContext());
    }

    @PostMapping("/bulk-operations")
    @Operation(summary = "Выполнить массовые операции над тест-кейсами")
    public Mono<List<AgentResult>> bulkOperations(@Valid @RequestBody TestCaseBulkOperationsRequest request) {
        return orchestratorService.runPipeline("bulk-operations", request.toAgentContext());
    }

    @PostMapping("/prioritize")
    @Operation(summary = "Определить приоритет тест-кейса на основе анализа")
    public Mono<List<AgentResult>> prioritizeTestCase(@Valid @RequestBody TestCasePrioritizeRequest request) {
        return orchestratorService.runPipeline("test-case-prioritizer", request.toAgentContext());
    }

    @PostMapping("/analyze-dependencies")
    @Operation(summary = "Анализировать зависимости между тест-кейсами")
    public Mono<List<AgentResult>> analyzeDependencies(@Valid @RequestBody TestCaseDependencyRequest request) {
        return orchestratorService.runPipeline("test-case-dependency-analyzer", request.toAgentContext());
    }

    @PostMapping("/smart-tags")
    @Operation(summary = "Получить умные теги для тест-кейса")
    public Mono<List<AgentResult>> getSmartTags(@Valid @RequestBody TestCaseSmartTagRequest request) {
        return orchestratorService.runPipeline("test-case-smart-tagger", request.toAgentContext());
    }

    @PostMapping("/generate-from-confluence")
    @Operation(summary = "Сгенерировать тест-кейсы из страницы Confluence")
    public Mono<List<AgentResult>> generateTestCasesFromConfluence(@Valid @RequestBody ConfluenceTestGenRequest request) {
        return orchestratorService.runPipeline("confluence-test-generation-pipeline", request.toAgentContext());
    }

    @PostMapping("/generate-checklist")
    @Operation(summary = "Сгенерировать чек-лист для ручного тестирования из описания")
    public Mono<List<AgentResult>> generateChecklist(@Valid @RequestBody ChecklistGenerationRequest request) {
        return orchestratorService.runPipeline("checklist-generation-pipeline", request.toAgentContext());
    }

    @PostMapping("/verify")
    @Operation(summary = "Проверить качество существующего автотеста")
    public Mono<List<AgentResult>> verifyTestCode(@Valid @RequestBody TestVerificationRequest request) {
        return orchestratorService.runPipeline("test-verifier-pipeline", request.toAgentContext());
    }

    @PostMapping("/refactor")
    @Operation(summary = "Проанализировать и предложить рефакторинг для автотеста")
    public Mono<List<AgentResult>> refactorTestCode(@Valid @RequestBody TestRefactoringRequest request) {
        return orchestratorService.runPipeline("test-smell-refactoring-pipeline", request.toAgentContext());
    }

    @PostMapping("/pair-test")
    @Operation(summary = "Сгенерировать набор тестов с помощью двух AI-агентов (self-play)")
    public Mono<List<AgentResult>> runPairTesting(@Valid @RequestBody PairTestingRequest request) {
        return orchestratorService.runPipeline("agentic-pair-testing-pipeline", request.toAgentContext());
    }

    @PostMapping("/explain-and-analyze-coverage")
    @Operation(summary = "Проанализировать тестовое покрытие и объяснить сгенерированные тесты (XAI)")
    public Mono<List<AgentResult>> analyzeTestCoverage(@Valid @RequestBody TestOracleRequest request) {
        return orchestratorService.runPipeline("xai-test-oracle-pipeline", request.toAgentContext());
    }

    @PostMapping("/mentor-review")
    @Operation(summary = "Получить менторское ревью для автотеста (XAI)")
    public Mono<List<AgentResult>> getMentorshipReview(@Valid @RequestBody TestMentorshipRequest request) {
        return orchestratorService.runPipeline("test-mentor-pipeline", request.toAgentContext());
    }

    @PostMapping("/build-checklist")
    @Operation(summary = "Построить комплексный, иерархический чек-лист")
    public Mono<List<AgentResult>> buildChecklist(@Valid @RequestBody ChecklistBuilderRequest request) {
        return orchestratorService.runPipeline("checklist-building-pipeline", request.toAgentContext());
    }

    @PostMapping("/assist-bug-reporting")
    @Operation(summary = "Получить помощь в создании баг-репорта")
    public Mono<List<AgentResult>> assistBugReporting(@Valid @RequestBody BugReportAssistanceRequest request) {
        return orchestratorService.runPipeline("bug-reporting-assistance-pipeline", request.toAgentContext());
    }
}
