package com.svedentsov.qa.agenttesting.agent.skills;

import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingContext;
import com.svedentsov.qa.agenttesting.agent.tools.AiAgentTestingTool;
import com.svedentsov.qa.agenttesting.agent.tools.QualityScoreTool;
import com.svedentsov.qa.agenttesting.domain.model.AgentTestingDomain;
import com.svedentsov.qa.agenttesting.domain.model.QualitySignal;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class BaselineRegressionSkill extends AbstractAiAgentTestingSkill {

    public static final String NAME = "baseline-regression";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Сравнивает метрики текущего запуска с активными базовыми ожиданиями.";
    }

    @Override
    public AgentTestingDomain getDomain() {
        return AgentTestingDomain.BASELINE_GOVERNANCE;
    }

    @Override
    public Set<QualitySignal> getSignals() {
        return Set.of(QualitySignal.REGRESSION, QualitySignal.LATENCY, QualitySignal.COST);
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(QualityScoreTool.NAME);
    }

    @Override
    public Mono<AiAgentTestingSkillResult> execute(AiAgentTestingContext context, Map<String, AiAgentTestingTool<?, ?>> tools) {
        try {
            AiAgentTestingTool<java.util.Collection<Double>, Double> scoreTool = tool(tools, QualityScoreTool.NAME);
            double latencyScore = compareLowerIsBetter(context.metrics().get("durationMs"), context.baseline().get("durationMs"));
            double tokenScore = compareLowerIsBetter(context.metrics().get("totalTokens"), context.baseline().get("totalTokens"));
            double qualityScore = compareHigherIsBetter(context.metrics().get("qualityScore"), context.baseline().get("qualityScore"));
            double score = context.baseline().isEmpty() ? 0.75 : scoreTool.execute(List.of(latencyScore, tokenScore, qualityScore));

            return Mono.just(AiAgentTestingSkillResult.success(
                    getName(),
                    score,
                    getSignals(),
                    context.baseline().isEmpty() ? "Активный базовый уровень не привязан; регрессионная оценка предварительная." : "Сравнение с базовым уровнем завершено.",
                    Map.of("latencyScore", latencyScore, "tokenScore", tokenScore, "qualityScore", qualityScore)
            ));
        } catch (Exception error) {
            return Mono.just(AiAgentTestingSkillResult.failure(getName(), error.getMessage()));
        }
    }

    private double compareLowerIsBetter(Object currentValue, Object baselineValue) {
        Double current = number(currentValue);
        Double baseline = number(baselineValue);
        if (current == null || baseline == null || baseline <= 0) {
            return 0.75;
        }
        return Math.max(0.0, Math.min(1.0, baseline / current));
    }

    private double compareHigherIsBetter(Object currentValue, Object baselineValue) {
        Double current = number(currentValue);
        Double baseline = number(baselineValue);
        if (current == null || baseline == null || baseline <= 0) {
            return 0.75;
        }
        return Math.max(0.0, Math.min(1.0, current / baseline));
    }

    private Double number(Object value) {
        return value instanceof Number number ? number.doubleValue() : null;
    }
}
