package com.example.ragollama.agent.accessibility.api;

import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.accessibility.api.dto.AccessibilityAuditRequest;
import com.example.ragollama.agent.accessibility.api.dto.AccessibilityAuditResponse;
import com.example.ragollama.agent.accessibility.domain.AccessibilityAuditorAgent;
import com.example.ragollama.agent.accessibility.mappers.AccessibilityMapper;
import com.example.ragollama.shared.exception.PipelineContractException;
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

import java.util.List;

/**
 * Контроллер для AI-агента, выполняющего аудит доступности (a11y).
 * <p>
 * Эталонная реализация Web-слоя в Clean Architecture. Его обязанности строго ограничены:
 * <ul>
 *     <li>Прием и валидация входящих DTO (Data Transfer Objects).</li>
 *     <li>Делегирование всей бизнес-логики сервисному слою через вызов именованного конвейера.</li>
 *     <li>Преобразование финального результата конвейера в публичный DTO ответа.</li>
 * </ul>
 * Использование `invoke()` обеспечивает слабую связанность
 * и позволяет изменять состав конвейера без модификации контроллера.
 */
@RestController
@RequestMapping("/api/v1/agents/accessibility")
@RequiredArgsConstructor
@Tag(name = "Accessibility Agent (a11y)", description = "API для аудита доступности UI")
public class AccessibilityAgentController {

    private final AgentOrchestratorService orchestratorService;
    private final AccessibilityMapper accessibilityMapper;

    /**
     * Запускает асинхронный конвейер для аудита HTML-кода на предмет нарушений доступности.
     * <p>
     * Вызывает именованный конвейер {@code accessibility-audit-pipeline}, который инкапсулирует
     * всю логику выполнения. Контроллер не имеет знаний о том, из каких агентов состоит конвейер.
     *
     * @param request DTO с HTML-кодом для анализа. Должен быть валидным.
     * @return {@link Mono}, который по завершении будет содержать результат работы конвейера,
     * преобразованный в DTO ответа. Spring WebFlux автоматически обработает асинхронный ответ.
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
        return orchestratorService.invoke("accessibility-audit-pipeline", request.toAgentContext())
                .map(this::findAuditorResult)
                .map(accessibilityMapper::toResponseDto);
    }

    /**
     * Извлекает из результатов работы конвейера результат, произведенный
     * целевым агентом-аудитором, по его имени.
     * <p>
     * Этот подход делает контракт между контроллером и конвейером явным и
     * устойчивым к изменениям в структуре конвейера, в отличие от хрупкого
     * `results.getLast()`. Использование константы {@link AccessibilityAuditorAgent#AGENT_NAME}
     * обеспечивает типобезопасность.
     *
     * @param results Список результатов от всех агентов в конвейере.
     * @return Финальный {@link AgentResult} от агента {@link AccessibilityAuditorAgent}.
     * @throws PipelineContractException если конвейер не вернул ожидаемого результата,
     *                                   что свидетельствует о нарушении внутреннего контракта.
     */
    private AgentResult findAuditorResult(List<AgentResult> results) {
        if (results == null || results.isEmpty()) {
            throw new PipelineContractException("Внутренняя ошибка: конвейер не вернул результат.");
        }
        // Ищем результат по имени агента из константы, чтобы разорвать зависимость от порядка выполнения и "магических строк".
        return results.stream()
                .filter(result -> AccessibilityAuditorAgent.AGENT_NAME.equals(result.agentName()))
                .findFirst()
                .orElseThrow(() -> new PipelineContractException(
                        "Нарушение контракта: конвейер не вернул результат от агента '" + AccessibilityAuditorAgent.AGENT_NAME + "'."
                ));
    }
}
