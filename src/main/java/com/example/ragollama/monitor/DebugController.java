package com.example.ragollama.monitor;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/**
 * Контроллер для отладочных операций.
 * <p>
 * Предоставляет эндпоинты для выполнения служебных действий, таких как
 * генерация тестовых данных.
 */
@RestController
@RequestMapping("/api/v1/debug")
@RequiredArgsConstructor
@Tag(name = "Debug API", description = "API для отладки и генерации тестовых данных")
public class DebugController {

    private final DebugSeedingService seedingService;

    /**
     * Запускает генерацию тестовых данных для страницы L6-монитора.
     * <p>
     * Этот метод делегирует всю логику по созданию и сохранению тестовых
     * сущностей специализированному сервису {@link DebugSeedingService}.
     *
     * @return {@link Mono} с {@link ResponseEntity}, сигнализирующий об успешном запуске.
     */
    @PostMapping("/seed-monitor-data")
    @Operation(summary = "Сгенерировать тестовые данные для L6-монитора")
    public Mono<ResponseEntity<Void>> seedMonitorData() {
        return seedingService.seedMonitorData().thenReturn(ResponseEntity.ok().build());
    }
}
