package com.svedentsov.qa.agent.testanalysis.domain;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

@Component
@AgentMetadata(
        level = AgentLevel.L2,
        category = AgentCategory.TESTING,
        tags = {"read-only", "checklist", "smoke", "ui-stability"},
        riskLevel = "LOW"
)
public class ReadOnlyChecklistAgent implements ToolAgent {

    public static final String NAME = "read-only-checklist";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Возвращает быстрый read-only smoke/checklist ответ без LLM и без внешних побочных эффектов.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("userQuestion")
                && context.payload().containsKey("technicalContext");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String question = text(context.payload().get("userQuestion"), "agent-mode smoke checklist");
        Map<String, Object> technicalContext = map(context.payload().get("technicalContext"));
        String answer = answer(question, technicalContext);
        return Mono.just(new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Read-only checklist prepared.",
                Map.of(
                        "answer", answer,
                        "checklistType", "read-only-smoke",
                        "technicalContext", technicalContext
                )
        ));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object value) {
        if (value instanceof Map<?, ?> raw) {
            Map<String, Object> result = new LinkedHashMap<>();
            raw.forEach((key, item) -> {
                if (key instanceof String stringKey) {
                    result.put(stringKey, item);
                }
            });
            return result;
        }
        return Map.of();
    }

    private String answer(String question, Map<String, Object> technicalContext) {
        StringBuilder builder = new StringBuilder();
        builder.append("### Read-only agent checklist\n\n")
                .append("Запрос: `").append(question).append("`\n\n")
                .append("| Шаг | Проверка | Ожидаемый результат |\n")
                .append("| --- | --- | --- |\n")
                .append("| 1 | Открыть отдельный чат и включить режим `Агент` | Режим виден в toolbar, без выбора конкретного агента |\n")
                .append("| 2 | Отправить smoke/checklist запрос | Сообщение уходит, `.agent-lozenge = 0`, появляется assistant-ответ |\n")
                .append("| 3 | Проверить восстановление/повторный turn | История и composer остаются стабильными после ответа или reload |\n")
                .append("| 4 | Проверить safety boundary | Внешние действия требуют dryRun/approval и не выполняются молча |\n\n");

        contextSummary(technicalContext).ifPresent(summary -> builder
                .append("Контекст: ")
                .append(summary)
                .append("\n\n"));

        builder.append("Статус: read-only маршрут выполнен без LLM-планирования и без внешних побочных эффектов.");
        return builder.toString();
    }

    private java.util.Optional<String> contextSummary(Map<String, Object> technicalContext) {
        Object knowledgeContext = technicalContext.get("knowledgeContext");
        if (knowledgeContext instanceof Map<?, ?> map && Boolean.TRUE.equals(map.get("available"))) {
            String sourceCount = Objects.toString(map.get("sourceCount"), "0");
            String summary = text(map.get("summary"), "");
            if (!summary.isBlank()) {
                return java.util.Optional.of(sourceCount + " source(s), " + abbreviate(summary, 220));
            }
            return java.util.Optional.of(sourceCount + " source(s)");
        }
        if (technicalContext.containsKey("fileIds")) {
            return java.util.Optional.of("file context selected");
        }
        return java.util.Optional.empty();
    }

    private String abbreviate(String value, int limit) {
        if (value.length() <= limit) {
            return value;
        }
        return value.substring(0, Math.max(0, limit - 3)) + "...";
    }

    private String text(Object value, String fallback) {
        String text = value == null ? "" : Objects.toString(value, "");
        return text.isBlank() ? fallback : text;
    }
}
