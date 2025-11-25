package com.example.ragollama.consciousness;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/monitor")
@RequiredArgsConstructor
@Tag(name = "Consciousness Monitor", description = "API для наблюдения за внутренним состоянием AI")
public class ConsciousnessController {

    private final CoreEmotionStateService emotionStateService;

    @GetMapping("/emotion-state")
    @Operation(summary = "Получить текущее эмоциональное состояние системы")
    public Mono<AiEmotionState> getCurrentState() {
        return emotionStateService.getCurrentState();
    }
}
