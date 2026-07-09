package com.svedentsov.qa.agent.executive.api;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.executive.api.dto.FinancialAnalysisRequest;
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
@RequestMapping("/api/v1/governance")
@RequiredArgsConstructor
@Tag(name = "Governance Agents")
public class FinancialGovernorController {

    private final AgentPipelineExecutionService orchestratorService;

    @PostMapping("/analyze-roi")
    @Operation(summary = "Проанализировать затраты и ROI инженерных инициатив (AI CFO)")
    public Mono<List<AgentResult>> analyzeFinancials(@Valid @RequestBody FinancialAnalysisRequest request) {
        return orchestratorService.runPipeline("financial-roi-analysis-pipeline", request.toAgentContext());
    }
}
