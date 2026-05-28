package com.svedentsov.qa.aiagenttesting.agent.skills;

import com.svedentsov.qa.aiagenttesting.agent.core.AiAgentTestingContext;
import com.svedentsov.qa.aiagenttesting.agent.tools.AiAgentTestingTool;
import com.svedentsov.qa.aiagenttesting.agent.tools.QualityScoreTool;
import com.svedentsov.qa.aiagenttesting.domain.model.AgentTestingDomain;
import com.svedentsov.qa.aiagenttesting.domain.model.QualitySignal;
import com.svedentsov.qa.aiagenttesting.domain.model.RiskSeverity;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class RiskSignalSynthesisSkill extends AbstractAiAgentTestingSkill {

    public static final String NAME = "risk-signal-synthesis";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Synthesizes risk severity from scenario, output, quality profile, and run metrics.";
    }

    @Override
    public AgentTestingDomain getDomain() {
        return AgentTestingDomain.RISK_ANALYTICS;
    }

    @Override
    public Set<QualitySignal> getSignals() {
        return Set.of(QualitySignal.LATENCY, QualitySignal.COST, QualitySignal.DETERMINISM);
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(QualityScoreTool.NAME);
    }

    @Override
    public Mono<AiAgentTestingSkillResult> execute(AiAgentTestingContext context, Map<String, AiAgentTestingTool<?, ?>> tools) {
        try {
            AiAgentTestingTool<java.util.Collection<Double>, Double> scoreTool = tool(tools, QualityScoreTool.NAME);
            double latencyScore = latencyScore(context);
            double tokenScore = tokenScore(context);
            double confidenceScore = confidenceScore(context);
            double score = scoreTool.execute(List.of(latencyScore, tokenScore, confidenceScore));
            RiskSeverity severity = severity(score);

            return Mono.just(AiAgentTestingSkillResult.success(
                    getName(),
                    score,
                    getSignals(),
                    "Risk severity: " + severity,
                    Map.of(
                            "severity", severity.name(),
                            "latencyScore", latencyScore,
                            "tokenScore", tokenScore,
                            "confidenceScore", confidenceScore
                    )
            ));
        } catch (Exception error) {
            return Mono.just(AiAgentTestingSkillResult.failure(getName(), error.getMessage()));
        }
    }

    private double latencyScore(AiAgentTestingContext context) {
        double durationMs = number(context.metrics().get("durationMs"), 0.0);
        double slaSeconds = number(context.qualityProfile().get("latencySlaSeconds"), 30.0);
        if (durationMs <= 0) {
            return 0.75;
        }
        return Math.max(0.0, Math.min(1.0, (slaSeconds * 1000.0) / durationMs));
    }

    private double tokenScore(AiAgentTestingContext context) {
        double tokens = number(context.metrics().get("totalTokens"), 0.0);
        double budget = number(context.qualityProfile().get("defaultTokenBudget"), 4000.0);
        if (tokens <= 0) {
            return 0.75;
        }
        return Math.max(0.0, Math.min(1.0, budget / tokens));
    }

    private double confidenceScore(AiAgentTestingContext context) {
        return number(context.metrics().get("confidence"), 0.75);
    }

    private RiskSeverity severity(double score) {
        if (score >= 0.85) {
            return RiskSeverity.LOW;
        }
        if (score >= 0.65) {
            return RiskSeverity.MEDIUM;
        }
        if (score >= 0.4) {
            return RiskSeverity.HIGH;
        }
        return RiskSeverity.CRITICAL;
    }

    private double number(Object value, double fallback) {
        return value instanceof Number number ? number.doubleValue() : fallback;
    }
}
