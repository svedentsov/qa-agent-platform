package com.svedentsov.qa.optimization.api;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.optimization.api.dto.TestDataRequest;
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
@RequestMapping("/api/v1/test-data")
@RequiredArgsConstructor
@Tag(name = "Test DataOps Orchestrator", description = "API для интеллектуальной генерации тестовых данных")
public class TestDataOpsController {

    private final AgentPipelineExecutionService orchestratorService;

    @PostMapping("/request")
    @Operation(summary = "Запросить тестовые данные на естественном языке")
    public Mono<List<AgentResult>> requestTestData(@Valid @RequestBody TestDataRequest request) {
        return orchestratorService.runPipeline("test-data-ops-pipeline", request.toAgentContext());
    }
}
