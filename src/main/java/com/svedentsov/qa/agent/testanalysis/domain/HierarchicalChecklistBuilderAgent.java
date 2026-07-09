package com.svedentsov.qa.agent.testanalysis.domain;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
@AgentMetadata(
        level = AgentLevel.L3,
        category = AgentCategory.UX_UI,
        tags = {"hierarchical-checklist", "test-planning", "ux"},
        riskLevel = "LOW"
)
public class HierarchicalChecklistBuilderAgent implements ToolAgent {

    @Override
    public String getName() {
        return "hierarchical-checklist-builder";
    }

    @Override
    public String getDescription() {
        return "Строит иерархический, контекстно-богатый план тестирования.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        Map<String, Object> payload = payload(context);
        return !firstText(payload, "feature", "functionality", "requirementsText").isBlank();
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = payload(context);
        String feature = firstText(payload, "feature", "functionality", "requirementsText");
        String contextText = firstText(payload, "context", "description");

        List<Map<String, Object>> hierarchy = List.of(
                node("L1", "Цель проверки", feature, List.of(
                        node("L1.1", "Бизнес-результат", "Пользователь достигает цели без обходных действий", List.of()),
                        node("L1.2", "Риски", "Ошибки валидации, потеря состояния, непонятная обратная связь", List.of())
                )),
                node("L2", "Сценарии", "Покрыть happy path, negative path и восстановление", List.of(
                        node("L2.1", "Happy path", "Основное успешное действие и подтверждение результата", List.of()),
                        node("L2.2", "Negative path", "Невалидные входные данные и недоступные действия", List.of()),
                        node("L2.3", "Recovery", "Повтор после ошибки, reload, сохранение состояния", List.of())
                )),
                node("L3", "Наблюдаемость", "Проверить события, логи, trace и user-visible evidence", List.of())
        );

        Map<String, Object> result = Map.of(
                "feature", feature,
                "context", contextText,
                "hierarchy", hierarchy,
                "nodeCount", 8
        );
        return Mono.just(new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Иерархический чек-лист подготовлен: 8 узлов.",
                Map.of("hierarchicalChecklist", result)
        ));
    }

    private Map<String, Object> node(String id, String title, String objective, List<Map<String, Object>> children) {
        return Map.of("id", id, "title", title, "objective", objective, "children", children);
    }

    private Map<String, Object> payload(AgentContext context) {
        return context == null || context.payload() == null ? Map.of() : context.payload();
    }

    private String firstText(Map<String, Object> payload, String... keys) {
        for (String key : keys) {
            String value = Objects.toString(payload.get(key), "").trim();
            if (!value.isBlank()) {
                return value;
            }
        }
        return "";
    }
}
