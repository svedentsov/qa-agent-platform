package com.example.ragollama.scaffolding.api;

import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.scaffolding.api.dto.ScaffoldFeatureRequest;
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

/**
 * API-контроллер для доступа к возможностям генерации каркасного кода.
 */
@RestController
@RequestMapping("/api/v1/scaffolding")
@RequiredArgsConstructor
@Tag(name = "Feature Scaffolding API", description = "API для автоматической генерации кода (Scaffolding)")
public class FeatureScaffoldingController {

    private final AgentOrchestratorService orchestratorService;

    /**
     * Запускает полный конвейер для генерации каркаса новой фичи.
     *
     * @param request DTO с пользовательской историей.
     * @return {@link Mono} со списком результатов от всех задействованных агентов,
     * содержащим сгенерированные фрагменты кода.
     */
    @PostMapping("/feature")
    @Operation(summary = "Сгенерировать полный full-stack каркас для новой фичи")
    public Mono<List<AgentResult>> scaffoldFeature(@Valid @RequestBody ScaffoldFeatureRequest request) {
        return orchestratorService.invoke("daedalus-scaffolding-pipeline", request.toAgentContext());
    }
}
