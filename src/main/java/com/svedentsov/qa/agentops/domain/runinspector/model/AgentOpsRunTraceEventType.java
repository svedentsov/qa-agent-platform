package com.svedentsov.qa.agentops.domain.runinspector.model;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public enum AgentOpsRunTraceEventType {

    USER_INPUT(
            "user_input",
            "Входные данные",
            "Фиксирует нормализованный пользовательский запрос или тестовый пример перед запуском агента.",
            false,
            false
    ),
    AGENT_START(
            "agent_start",
            "Старт агента",
            "Фиксирует момент передачи запроса агенту или модели.",
            false,
            false
    ),
    TOOL_CALL(
            "tool_call",
            "Вызов инструмента",
            "Фиксирует обращение агента к внешнему инструменту, базе знаний или интеграции.",
            false,
            false
    ),
    AGENT_OUTPUT(
            "agent_output",
            "Ответ агента",
            "Фиксирует фактический ответ агента, который проходит валидацию и оценку.",
            true,
            false
    ),
    RESPONSE_VALIDATION(
            "response_validation",
            "Валидация ответа",
            "Фиксирует результат проверки фактического ответа на валидный JSON и соответствие JSON-схеме.",
            true,
            false
    ),
    SCORECARD_CALCULATED(
            "scorecard_calculated",
            "Оценочная карта рассчитана",
            "Фиксирует завершение расчета метрик качества и итоговой оценочной карты.",
            true,
            false
    ),
    BASELINE_COMPARISON(
            "baseline_comparison",
            "Сравнение с эталоном",
            "Фиксирует расчет дельты между текущим запуском и выбранной базовой версией.",
            false,
            false
    ),
    ERROR(
            "error",
            "Ошибка",
            "Фиксирует ошибку исполнения, таймаут, отмену или отказ внешней зависимости.",
            true,
            true
    );

    private final String code;
    private final String label;
    private final String description;
    private final boolean terminal;
    private final boolean failure;

    AgentOpsRunTraceEventType(
            String code,
            String label,
            String description,
            boolean terminal,
            boolean failure
    ) {
        this.code = code;
        this.label = label;
        this.description = description;
        this.terminal = terminal;
        this.failure = failure;
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    public String description() {
        return description;
    }

    public boolean terminal() {
        return terminal;
    }

    public boolean failure() {
        return failure;
    }

    public static Optional<AgentOpsRunTraceEventType> from(String value) {
        String normalized = normalize(value);
        if (normalized.isEmpty()) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(type -> type.code.equals(normalized))
                .findFirst();
    }

    public static boolean isKnown(String value) {
        return from(value).isPresent();
    }

    public static String canonicalCode(String value) {
        return from(value)
                .map(AgentOpsRunTraceEventType::code)
                .orElse(normalize(value));
    }

    public static List<String> knownCodes() {
        return Arrays.stream(values())
                .map(AgentOpsRunTraceEventType::code)
                .toList();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
