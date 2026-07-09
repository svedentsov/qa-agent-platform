package com.svedentsov.qa.agent.knowledgegaps.api;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.knowledgegaps.api.dto.KnowledgeGapAnalysisRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;

@RestController
@RequestMapping("/api/v1/knowledge-gaps")
@RequiredArgsConstructor
@Tag(name = "Knowledge Gaps API", description = "API для анализа и приоритизации тем для новой документации")
public class KnowledgeGapsController {

    private final AgentPipelineExecutionService orchestratorService;

    @GetMapping("/analyze")
    @Operation(summary = "Проанализировать и сгруппировать пробелы в базе знаний")
    public Mono<List<AgentResult>> analyzeKnowledgeGaps(@Valid KnowledgeGapAnalysisRequest request) {
        return orchestratorService.runPipeline("knowledge-expansion-pipeline", request.toAgentContext());
    }
}
