package com.svedentsov.qa.optimization.api;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.optimization.api.dto.PromptTestRequest;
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
@RequestMapping("/api/v1/prompt-testing")
@RequiredArgsConstructor
@Tag(name = "Prompt Tester Agent", description = "API для проведения A/B-тестирования промптов")
public class PromptTestController {

    private final AgentPipelineExecutionService orchestratorService;

    @PostMapping("/run")
    @Operation(summary = "Запустить A/B-тест для новой версии промпта")
    public Mono<List<AgentResult>> runPromptTest(@Valid @RequestBody PromptTestRequest request) {
        return orchestratorService.runPipeline("prompt-testing-pipeline", request.toAgentContext());
    }
}
