package com.example.ragollama.agent.accessibility.api;

import com.example.ragollama.agent.accessibility.api.dto.AccessibilityAuditRequest;
import com.example.ragollama.agent.accessibility.api.dto.AccessibilityAuditResponse;
import com.example.ragollama.agent.accessibility.service.AccessibilityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/**
 * Контроллер для AI-агента, выполняющего аудит доступности (a11y).
 * <p>
 * Эталонная реализация Web-слоя в Clean Architecture. Его обязанности строго ограничены:
 * <ul>
 *     <li>Прием и валидация входящих DTO (Data Transfer Objects).</li>
 *     <li>Делегирование всей бизнес-логики специализированному сервисному слою.</li>
 *     <li>Преобразование доменного результата в публичный DTO ответа.</li>
 * </ul>
 * Этот подход обеспечивает максимальную слабую связанность и высокую тестируемость.
 */
@RestController
@RequestMapping("/api/v1/agents/accessibility")
@RequiredArgsConstructor
@Tag(name = "Accessibility Agent (a11y)", description = "API для аудита доступности UI")
public class AccessibilityAgentController {

    private final AccessibilityService accessibilityService;

    /**
     * Запускает асинхронный конвейер для аудита HTML-кода на предмет нарушений доступности.
     *
     * @param request DTO с HTML-кодом для анализа.
     * @return {@link Mono} с DTO, содержащим полный отчет об аудите.
     */
    @PostMapping("/audit")
    @Operation(
            summary = "Провести аудит доступности (a11y) для HTML-кода",
            description = "Принимает HTML-код страницы и асинхронно запускает конвейер для его анализа. " +
                    "Возвращает отчет с резюме, рекомендациями и списком технических нарушений.")
    @ApiResponse(
            responseCode = "200",
            description = "Аудит успешно завершен",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = AccessibilityAuditResponse.class)))
    @ApiResponse(responseCode = "400", description = "Некорректный запрос (например, пустой HTML)")
    public Mono<AccessibilityAuditResponse> auditAccessibility(@Valid @RequestBody AccessibilityAuditRequest request) {
        return accessibilityService.audit(request.htmlContent())
                .map(AccessibilityAuditResponse::new);
    }
}
