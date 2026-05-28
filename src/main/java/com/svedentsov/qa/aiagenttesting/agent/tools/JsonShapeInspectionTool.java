package com.svedentsov.qa.aiagenttesting.agent.tools;

import com.svedentsov.qa.aiagenttesting.domain.model.QualitySignal;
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
        return "Compares expected and actual JSON shape for scenario oracle checks.";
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
                .forEach(key -> missing.put(key, "Missing top-level key"));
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
