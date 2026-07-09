package com.svedentsov.qa.agent.datageneration.api;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.datageneration.api.dto.DataGenerationRequest;
import com.svedentsov.qa.agent.datageneration.api.dto.DataSubsetRequest;
import com.svedentsov.qa.agent.datageneration.api.dto.SyntheticDataDpRequest;
import com.svedentsov.qa.agent.datageneration.api.dto.SyntheticDataRequest;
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
@RequestMapping("/api/v1/agents/data")
@RequiredArgsConstructor
@Tag(name = "Data Generation Agents", description = "API для генерации синтетических данных и моков")
public class DataGenerationController {

    private final AgentPipelineExecutionService orchestratorService;

    @PostMapping("/generate-mock")
    @Operation(summary = "Сгенерировать моковые данные для Java-класса",
            description = "Принимает исходный код Java DTO или Entity и генерирует " +
                    "указанное количество JSON-объектов с реалистичными данными.")
    public Mono<List<AgentResult>> generateMockData(@Valid @RequestBody SyntheticDataRequest request) {
        return orchestratorService.runPipeline(
                "synthetic-data-generation-pipeline", request.toAgentContext()
        );
    }

    @PostMapping("/create-subset")
    @Operation(summary = "Создать и замаскировать подмножество данных из БД",
            description = "Принимает DDL таблицы и цель на естественном языке. AI генерирует SQL, " +
                    "который выполняется после вашего одобрения, а результат маскируется.")
    public Mono<List<AgentResult>> createDataSubset(@Valid @RequestBody DataSubsetRequest request) {
        return orchestratorService.runPipeline("data-subset-masking-pipeline", request.toAgentContext());
    }

    @PostMapping("/create-dp-subset")
    @Operation(summary = "Создать синтетические данные с дифференциальной приватностью (DP)")
    public Mono<List<AgentResult>> createDpDataSubset(@Valid @RequestBody SyntheticDataDpRequest request) {
        return orchestratorService.runPipeline("dp-synthetic-data-pipeline", request.toAgentContext());
    }

    @PostMapping("/generate-statistical-data")
    @Operation(summary = "Сгенерировать статистически-релевантные данные")
    public Mono<List<AgentResult>> generateStatisticalData(@Valid @RequestBody DataGenerationRequest request) {
        return orchestratorService.runPipeline("statistical-data-generation-pipeline", request.toAgentContext());
    }
}
