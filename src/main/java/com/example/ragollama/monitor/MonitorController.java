package com.example.ragollama.monitor;

import com.example.ragollama.agent.dynamic.ExecutionStateRepository;
import com.example.ragollama.consciousness.AiConsciousnessLogRepository;
import com.example.ragollama.consciousness.AiEmotionState;
import com.example.ragollama.consciousness.CoreEmotionStateService;
import com.example.ragollama.monitor.dto.AiConsciousnessLogDto;
import com.example.ragollama.monitor.dto.AutonomousGoalDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Контроллер для предоставления данных дашборду "L6 Monitor".
 */
@RestController
@RequestMapping("/api/v1/monitor")
@RequiredArgsConstructor
@Tag(name = "L6 Monitor API", description = "API для наблюдения за мета-состоянием AI")
public class MonitorController {

    private final CoreEmotionStateService emotionStateService;
    private final AiConsciousnessLogRepository consciousnessLogRepository;
    private final ExecutionStateRepository executionStateRepository;

    /**
     * Получает текущее эмоциональное состояние AI.
     *
     * @return {@link Mono} с объектом состояния.
     */
    @GetMapping("/emotion-state")
    @Operation(summary = "Получить текущее эмоциональное состояние AI")
    public Mono<AiEmotionState> getEmotionState() {
        return emotionStateService.getCurrentState();
    }

    /**
     * Получает последние записи из журнала "сознания" AI.
     *
     * @return {@link Flux} с DTO записей журнала.
     */
    @GetMapping("/consciousness-log")
    @Operation(summary = "Получить последние записи из журнала сознания")
    public Flux<AiConsciousnessLogDto> getConsciousnessLog() {
        return consciousnessLogRepository
                .findAllBy(PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "created_at")))
                .map(AiConsciousnessLogDto::fromEntity);
    }

    /**
     * Получает историю автономно поставленных и выполненных целей.
     *
     * @return {@link Flux} с DTO выполненных целей.
     */
    @GetMapping("/autonomous-goals")
    @Operation(summary = "Получить историю автономно сгенерированных целей")
    public Flux<AutonomousGoalDto> getAutonomousGoals() {
        return executionStateRepository
                .findAll(Sort.by(Sort.Direction.DESC, "createdAt"))
                .take(20)
                .map(AutonomousGoalDto::fromEntity);
    }
}
