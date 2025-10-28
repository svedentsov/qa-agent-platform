package com.example.ragollama.prometheus.api;

import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.prometheus.api.dto.AnalogyRequest;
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
 * API-контроллер для доступа к продвинутым когнитивным функциям.
 */
@RestController
@RequestMapping("/api/v1/cognitive-engine")
@RequiredArgsConstructor
@Tag(name = "Cognitive Engine API", description = "API для доступа к продвинутым когнитивным функциям (Аналогии, Синтез)")
public class CognitiveEngineController {

    private final AgentOrchestratorService orchestratorService;

    /**
     * Запускает "Движок Аналогий" для поиска творческого решения проблемы.
     *
     * @param request DTO с описанием проблемы.
     * @return {@link Mono} с результатом работы {@code analogy-engine-agent}.
     */
    @PostMapping("/find-analogy")
    @Operation(summary = "Найти творческое решение проблемы по аналогии")
    public Mono<List<AgentResult>> findAnalogy(@Valid @RequestBody AnalogyRequest request) {
        return orchestratorService.invoke("analogy-engine-pipeline", request.toAgentContext());
    }
}
