package com.svedentsov.qa.agent.buganalysis.api;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.buganalysis.api.dto.BugReportSummaryRequest;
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
@RequestMapping("/api/v1/agents/bug-analyzer")
@RequiredArgsConstructor
@Tag(name = "Bug Analysis Agent", description = "API для анализа баг-репортов на дубликаты и улучшения качества")
public class BugAnalysisController {

    private final AgentPipelineExecutionService orchestratorService;

    @PostMapping("/summarize-and-check")
    @Operation(summary = "Структурировать отчет и проверить на дубликаты",
            description = "Принимает неструктурированный текст, описывающий проблему, использует LLM для " +
                    "его структурирования, а затем по улучшенному тексту ищет дубликаты.")
    public Mono<List<AgentResult>> summarizeAndCheckBugReport(@Valid @RequestBody BugReportSummaryRequest request) {
        AgentContext context = request.toAgentContext();
        return orchestratorService.runPipeline("bug-report-analysis-pipeline", context);
    }

    @PostMapping("/generate-repro-script")
    @Operation(summary = "Сгенерировать скрипт для воспроизведения бага",
            description = "Принимает неструктурированный текст, описывающий проблему, структурирует его " +
                    "и генерирует Java/RestAssured тест, который воспроизводит ошибку.")
    public Mono<List<AgentResult>> generateReproScript(@Valid @RequestBody BugReportSummaryRequest request) {
        AgentContext context = request.toAgentContext();
        return orchestratorService.runPipeline("bug-reproduction-pipeline", context);
    }
}
