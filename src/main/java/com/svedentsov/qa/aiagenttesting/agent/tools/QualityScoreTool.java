package com.svedentsov.qa.aiagenttesting.agent.tools;

import com.svedentsov.qa.aiagenttesting.domain.model.QualitySignal;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Objects;
import java.util.Set;

@Component
public class QualityScoreTool implements AiAgentTestingTool<Collection<Double>, Double> {

    public static final String NAME = "quality-score-calculator";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Aggregates normalized quality signals into a composite score.";
    }

    @Override
    public Set<QualitySignal> getSignals() {
        return Set.of(QualitySignal.ORACLE_MATCH, QualitySignal.POLICY_COMPLIANCE, QualitySignal.REGRESSION);
    }

    @Override
    public Double execute(Collection<Double> input) {
        if (input == null || input.isEmpty()) {
            return 0.0;
        }
        return input.stream()
                .filter(Objects::nonNull)
                .mapToDouble(value -> Math.max(0.0, Math.min(1.0, value)))
                .average()
                .orElse(0.0);
    }
}
