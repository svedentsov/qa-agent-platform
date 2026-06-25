package com.svedentsov.qa.agent.incidentresponse.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.incidentresponse.model.IncidentReport;
import com.svedentsov.qa.shared.exception.ProcessingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L4, category = AgentCategory.INCIDENT_RESPONSE, tags = {"incident", "response", "orchestration", "emergency"})
@RequiredArgsConstructor
public class IncidentCommanderAgent implements ToolAgent {

    private final AgentOrchestratorService orchestratorService;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "incident-commander";
    }

    @Override
    public String getDescription() {
        return "Планирует и запускает рабочий процесс реагирования на инцидент.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("incidentReport");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        IncidentReport report = toIncidentReport(context.payload().get("incidentReport"));
        try {
            String reportJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(report);
            String goal = "Произошел инцидент. Проанализируй отчет и спланируй действия по сдерживанию: откати проблемное изменение и создай тикет P1 для расследования.";
            log.info("IncidentCommander: цель '{}'. Запуск унифицированного оркестратора...", goal);
            if (isDryRun(context.payload())) {
                return Mono.just(new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Dry run: incident response workflow planned but not invoked.",
                        Map.of(
                                "incidentReport", report,
                                "workflowGoal", goal,
                                "dryRun", true
                        )
                ));
            }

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

    private IncidentReport toIncidentReport(Object rawReport) {
        if (rawReport instanceof IncidentReport report) {
            return report;
        }
        return objectMapper.convertValue(rawReport, IncidentReport.class);
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }
}
