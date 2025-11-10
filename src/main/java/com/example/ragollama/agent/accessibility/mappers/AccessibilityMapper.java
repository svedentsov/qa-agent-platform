package com.example.ragollama.agent.accessibility.mappers;

import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.accessibility.domain.AccessibilityAuditorAgent;
import com.example.ragollama.agent.accessibility.model.AccessibilityReport;
import com.example.ragollama.shared.exception.PipelineContractException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Компонент-маппер, отвечающий за преобразование внутреннего результата
 * работы агента ({@link AgentResult}) в чистую доменную модель ({@link AccessibilityReport}).
 */
@Component
@Slf4j
public class AccessibilityMapper {

    /**
     * Преобразует результат работы агента в доменную модель отчета.
     * <p>
     * Логика основана на строгом контракте: мы извлекаем из деталей результата
     * отчет по ключу {@link AccessibilityAuditorAgent#ACCESSIBILITY_REPORT_KEY} и
     * выполняем типобезопасную проверку перед преобразованием.
     *
     * @param agentResult Результат, возвращенный конвейером.
     * @return Доменная модель {@link AccessibilityReport}.
     * @throws PipelineContractException если в результате конвейера не найден
     *                                   ожидаемый {@link AccessibilityReport} или он имеет неверный тип.
     */
    public AccessibilityReport toReport(AgentResult agentResult) {
        log.debug("Маппинг результата от агента '{}' в доменную модель.", agentResult.agentName());
        Object reportObject = agentResult.details().get(AccessibilityAuditorAgent.ACCESSIBILITY_REPORT_KEY);
        if (reportObject instanceof AccessibilityReport report) {
            return report;
        }
        String foundType = (reportObject != null) ? reportObject.getClass().getName() : "null";
        log.error("Нарушение контракта: результат от агента '{}' не содержит AccessibilityReport по ключу '{}'. Вместо этого найден: {}",
                agentResult.agentName(), AccessibilityAuditorAgent.ACCESSIBILITY_REPORT_KEY, foundType);
        // Используем кастомное, семантически верное исключение.
        throw new PipelineContractException("Внутренняя ошибка: результат конвейера не содержит ожидаемый отчет.");
    }
}
