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
        category = AgentCategory.TESTING,
        tags = {"checklist", "test-design", "deterministic"},
        riskLevel = "LOW"
)
public class ChecklistGeneratorAgent implements ToolAgent {

    @Override
    public String getName() {
        return "checklist-generator";
    }

    @Override
    public String getDescription() {
        return "Генерирует практический чек-лист тестирования по функциональности.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return !text(payload(context).get("functionality")).isBlank();
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = payload(context);
        String functionality = text(payload.get("functionality"));
        String description = text(payload.get("description"));
        String testType = text(payload.getOrDefault("testType", "functional"));

        List<Map<String, Object>> sections = List.of(
                section("happy-path", "Основной поток", List.of(
                        item("1.1", "Проверить успешное выполнение: " + functionality, "HIGH", "functional"),
                        item("1.2", "Проверить сохранение и отображение результата пользователю", "HIGH", "functional")
                )),
                section("validation", "Валидация и ошибки", List.of(
                        item("2.1", "Проверить обязательные поля и граничные значения", "HIGH", "negative"),
                        item("2.2", "Проверить понятные сообщения об ошибках", "MEDIUM", "ux")
                )),
                section("regression", "Регрессия и интеграции", List.of(
                        item("3.1", "Проверить совместимость с существующими связанными сценариями", "MEDIUM", "regression"),
                        item("3.2", "Проверить аудит, события или side effects, если они есть", "MEDIUM", "integration")
                ))
        );

        Map<String, Object> checklist = Map.of(
                "title", "Чек-лист: " + functionality,
                "functionality", functionality,
                "description", description,
                "testType", testType,
                "sections", sections,
                "totalItems", 6
        );
        return Mono.just(new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Чек-лист подготовлен: 3 секции, 6 проверок.",
                Map.of("checklist", checklist)
        ));
    }

    private Map<String, Object> section(String id, String title, List<Map<String, Object>> items) {
        return Map.of("id", id, "title", title, "items", items);
    }

    private Map<String, Object> item(String id, String title, String priority, String category) {
        return Map.of("id", id, "title", title, "priority", priority, "category", category);
    }

    private Map<String, Object> payload(AgentContext context) {
        return context == null || context.payload() == null ? Map.of() : context.payload();
    }

    private String text(Object value) {
        return Objects.toString(value, "").trim();
    }
}
