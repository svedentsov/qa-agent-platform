package com.svedentsov.qa.agent.testanalysis.domain;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Локальный read-only агент для быстрых проверочных чек-листов.
 *
 * <p>Агент не обращается к языковой модели и не выполняет внешние действия.
 * Он полезен как стабильный инструмент для smoke/diagnostic сценариев, но не
 * должен подменять смысловое E2E доказательство работы агентского runtime.</p>
 */
@Component
@AgentMetadata(
        level = AgentLevel.L2,
        category = AgentCategory.TESTING,
        tags = {"read-only", "checklist", "smoke", "ui-stability"},
        riskLevel = "LOW"
)
public class ReadOnlyChecklistAgent implements ToolAgent {

    public static final String NAME = "read-only-checklist";
    private static final String QUESTION = "question";
    private static final String CONTEXT = "context";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Возвращает быстрый проверочный чек-лист только для чтения без языковой модели и без внешних побочных эффектов.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        Map<String, Object> payload = payload(context);
        return !text(payload.get(QUESTION), "").isBlank()
                && payload.get(CONTEXT) != null;
    }

    /**
     * Формирует детерминированный русскоязычный чек-лист из вопроса и
     * технического контекста.
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = payload(context);
        String question = text(payload.get(QUESTION), "проверка агентского режима");
        Map<String, Object> requestContext = map(payload.get(CONTEXT));
        String answer = answer(question, requestContext);
        AgentResult result = new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Чек-лист только для чтения подготовлен.",
                Map.of(
                        "answer", answer,
                        "checklistType", "проверка-только-для-чтения",
                        "context", requestContext
                )
        );
        long runtimeHoldMs = runtimeHoldMs(payload.get("runtimeHoldMs"));
        if (runtimeHoldMs <= 0) {
            return Mono.just(result);
        }
        return Mono.delay(Duration.ofMillis(runtimeHoldMs)).thenReturn(result);
    }

    private Map<String, Object> payload(AgentContext context) {
        return context == null || context.payload() == null ? Map.of() : context.payload();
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

    private String answer(String question, Map<String, Object> requestContext) {
        StringBuilder builder = new StringBuilder();
        builder.append("### Чек-лист агента только для чтения\n\n")
                .append("Запрос: `").append(humanReadableQuestion(question)).append("`\n\n")
                .append("| Шаг | Проверка | Ожидаемый результат |\n")
                .append("| --- | --- | --- |\n")
                .append("| 1 | Открыть отдельный чат и включить режим `Агент` | Режим виден на панели, без выбора конкретного агента |\n")
                .append("| 2 | Отправить проверочный запрос | Сообщение отправляется, лишние метки агентов не появляются, формируется ответ ассистента |\n")
                .append("| 3 | Проверить восстановление истории | История и поле ввода остаются стабильными после ответа или перезагрузки страницы |\n")
                .append("| 4 | Проверить границу безопасности | Внешние действия требуют пробного режима или подтверждения и не выполняются молча |\n\n");

        contextSummary(requestContext).ifPresent(summary -> builder
                .append("Контекст: ")
                .append(summary)
                .append("\n\n"));

        builder.append("Статус: маршрут только для чтения выполнен без планирования через языковую модель и без внешних побочных эффектов.");
        return builder.toString();
    }

    private String humanReadableQuestion(String question) {
        String result = text(question, "проверка агентского режима");
        int taskIndex = result.indexOf("Задача:");
        if (taskIndex >= 0) {
            result = result.substring(taskIndex + "Задача:".length()).trim();
        }
        if (containsMachineJson(result)) {
            return result;
        }
        return result
                .replace("read-only", "только для чтения")
                .replace("smoke/checklist", "проверочный чек-лист")
                .replace("assistant", "ассистент")
                .replace("toolbar", "панель")
                .replace("composer", "поле ввода")
                .replace("reload", "перезагрузка")
                .replace("turn", "ход")
                .replace("dryRun/approval", "пробный режим или подтверждение")
                .replace("safety boundary", "граница безопасности");
    }

    private boolean containsMachineJson(String value) {
        String candidate = text(value, "").trim();
        return (candidate.startsWith("{") && candidate.endsWith("}"))
                || candidate.matches("(?is).*\\b(?:payload|json|arguments|args|body)\\s*[:=]\\s*\\{.*");
    }

    private Optional<String> contextSummary(Map<String, Object> requestContext) {
        Object knowledgeContext = requestContext.get("knowledgeContext");
        if (knowledgeContext instanceof Map<?, ?> map && Boolean.TRUE.equals(map.get("available"))) {
            String sourceCount = Objects.toString(map.get("sourceCount"), "0");
            String summary = text(map.get("summary"), "");
            if (!summary.isBlank()) {
                return Optional.of(sourceCount + " источников, " + abbreviate(summary, 220));
            }
            return Optional.of(sourceCount + " источников");
        }
        if (requestContext.containsKey("fileIds")) {
            return Optional.of("выбран файловый контекст");
        }
        return Optional.empty();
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

    private long runtimeHoldMs(Object value) {
        long parsed = 0L;
        if (value instanceof Number number) {
            parsed = number.longValue();
        } else if (value instanceof String string && !string.isBlank()) {
            parsed = parseLong(string);
        }
        return Math.max(0L, Math.min(parsed, 5_000L));
    }

    private long parseLong(String value) {
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }
}
