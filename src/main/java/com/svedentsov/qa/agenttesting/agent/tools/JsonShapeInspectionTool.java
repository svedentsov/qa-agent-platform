package com.svedentsov.qa.agenttesting.agent.tools;

import com.svedentsov.qa.agenttesting.domain.model.QualitySignal;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@Component
public class JsonShapeInspectionTool implements AiAgentTestingTool<JsonShapeInspectionTool.Input, JsonShapeInspectionTool.Output> {

    public static final String NAME = "json-shape-inspector";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Сравнивает ожидаемую и фактическую структуру JSON для проверок сценарного оракула.";
    }

    @Override
    public Set<QualitySignal> getSignals() {
        return Set.of(QualitySignal.SCHEMA_VALIDITY, QualitySignal.ORACLE_MATCH);
    }

    @Override
    public Output execute(Input input) {
        Map<String, Object> expected = safe(input.expected());
        Map<String, Object> actual = safe(input.actual());
        Map<String, String> missing = new LinkedHashMap<>();
        expected.keySet().stream()
                .filter(key -> !actual.containsKey(key))
                .forEach(key -> missing.put(key, "Отсутствует ключ верхнего уровня"));
        double score = expected.isEmpty() ? 1.0 : Math.max(0.0, 1.0 - (missing.size() / (double) expected.size()));
        return new Output(score, missing, missing.isEmpty());
    }

    private Map<String, Object> safe(Map<String, Object> value) {
        return value == null ? Map.of() : value;
    }

    public record Input(Map<String, Object> expected, Map<String, Object> actual) {
    }

    public record Output(double score, Map<String, String> issues, boolean valid) {
    }
}
