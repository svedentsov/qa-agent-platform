package com.example.ragollama.agent.incidentresponse.domain;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.incidentresponse.model.IncidentReport;
import com.example.ragollama.shared.exception.ProcessingException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * Мета-агент L4-уровня, выступающий в роли "AI Incident Commander".
 * <p>
 * Принимает на вход структурированный отчет об инциденте и делегирует
 * унифицированному оркестратору задачу по планированию и выполнению
 * ответных действий.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L4)
@RequiredArgsConstructor
public class IncidentCommanderAgent implements ToolAgent {

    private final AgentOrchestratorService orchestratorService;
    private final ObjectMapper objectMapper;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "incident-commander-agent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Планирует и запускает рабочий процесс реагирования на инцидент.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().get("incidentReport") instanceof IncidentReport;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        IncidentReport report = (IncidentReport) context.payload().get("incidentReport");
        try {
            String reportJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(report);
            String goal = "Произошел инцидент. Проанализируй отчет и спланируй действия по сдерживанию: откати проблемное изменение и создай тикет P1 для расследования.";
            log.info("IncidentCommander: цель '{}'. Запуск унифицированного оркестратора...", goal);

            // Обогащаем контекст отчетом для планировщика
            Map<String, Object> newPayload = new java.util.HashMap<>(context.payload());
            newPayload.put("incidentReport", reportJson);
            AgentContext enrichedContext = new AgentContext(newPayload);

            return orchestratorService.invokeWorkflow(goal, enrichedContext)
                    .map(results -> new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            "План реагирования на инцидент успешно запущен.",
                            Map.of("incidentResponsePlan", results)
                    ));
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации отчета об инциденте.", e));
        }
    }
}
