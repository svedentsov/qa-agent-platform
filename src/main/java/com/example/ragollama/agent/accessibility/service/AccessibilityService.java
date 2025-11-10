package com.example.ragollama.agent.accessibility.service;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.accessibility.domain.AccessibilityAuditorAgent;
import com.example.ragollama.agent.accessibility.mappers.AccessibilityMapper;
import com.example.ragollama.agent.accessibility.model.AccessibilityReport;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * Сервис-фасад для бизнес-логики аудита доступности (a11y).
 * <p>
 * Этот сервис выступает в роли "Антикоррупционного слоя", инкапсулируя
 * детали взаимодействия с универсальным оркестратором и предоставляя
 * Web-слою (контроллеру) чистый, строго типизированный API.
 */
@Service
@RequiredArgsConstructor
public class AccessibilityService {

    private final AgentOrchestratorService orchestratorService;
    private final AccessibilityMapper accessibilityMapper;

    /**
     * Запускает полный конвейер аудита доступности для предоставленного HTML-кода.
     * <p>
     * Этот метод демонстрирует лучшие практики Clean Architecture:
     * <ol>
     *     <li>Принимает примитивный тип данных (String) из контроллера.</li>
     *     <li>Создает внутренний контекст {@link AgentContext}, используя строгий контракт
     *     (константу {@link AccessibilityAuditorAgent#HTML_CONTENT_KEY}).</li>
     *     <li>Вызывает именованный конвейер через универсальный оркестратор.</li>
     *     <li>Преобразует внутренний результат {@link com.example.ragollama.agent.AgentResult}
     *     в чистую доменную модель с помощью маппера.</li>
     * </ol>
     *
     * @param htmlContent HTML-код для анализа.
     * @return {@link Mono}, который по завершении будет содержать финальный {@link AccessibilityReport}.
     */
    public Mono<AccessibilityReport> audit(String htmlContent) {
        // Создание контекста инкапсулировано в сервисном слое.
        // Используем публичную константу из агента для создания надежного контракта.
        AgentContext context = new AgentContext(Map.of(AccessibilityAuditorAgent.HTML_CONTENT_KEY, htmlContent));
        // Инкапсуляция вызова именованного конвейера.
        return orchestratorService.invokeAndGetFinalResult("accessibility-audit-pipeline", context)
                .map(accessibilityMapper::toReport);
    }
}
