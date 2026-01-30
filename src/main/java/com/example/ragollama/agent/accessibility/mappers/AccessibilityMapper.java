package com.example.ragollama.agent.accessibility.mappers;

import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.accessibility.domain.AccessibilityAuditorAgent;
import com.example.ragollama.agent.accessibility.model.AccessibilityReport;
import com.example.ragollama.shared.exception.PipelineContractException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class AccessibilityMapper {

    public AccessibilityReport toReport(AgentResult agentResult) {
        log.debug("Маппинг результата от агента '{}' в доменную модель.", agentResult.agentName());
        Object reportObject = agentResult.details().get(AccessibilityAuditorAgent.ACCESSIBILITY_REPORT_KEY);
        if (reportObject instanceof AccessibilityReport report) {
            return report;
        }
        String foundType = (reportObject != null) ? reportObject.getClass().getName() : "null";
        log.error("Нарушение контракта: результат от агента '{}' не содержит AccessibilityReport по ключу '{}'. Вместо этого найден: {}",
                agentResult.agentName(), AccessibilityAuditorAgent.ACCESSIBILITY_REPORT_KEY, foundType);
        throw new PipelineContractException("Внутренняя ошибка: результат конвейера не содержит ожидаемый отчет.");
    }
}
