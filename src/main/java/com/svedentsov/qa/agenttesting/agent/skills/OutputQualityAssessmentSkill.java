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
public class OutputQualityAssessmentSkill extends AbstractAiAgentTestingSkill {

    public static final String NAME = "output-quality-assessment";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Оценивает плотность ответа, пригодность к разбору, трассируемость и пользу для сценария.";
    }

    @Override
    public AgentTestingDomain getDomain() {
        return AgentTestingDomain.RISK_ANALYTICS;
    }

    @Override
    public Set<QualitySignal> getSignals() {
        return Set.of(QualitySignal.SCHEMA_VALIDITY, QualitySignal.TRACEABILITY);
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(QualityScoreTool.NAME);
    }

    @Override
    public Mono<AiAgentTestingSkillResult> execute(AiAgentTestingContext context, Map<String, AiAgentTestingTool<?, ?>> tools) {
        try {
            AiAgentTestingTool<java.util.Collection<Double>, Double> scoreTool = tool(tools, QualityScoreTool.NAME);
            double parseScore = context.parsedOutput().isEmpty() ? 0.0 : 1.0;
            double rawScore = context.metadata().get("rawModelOutput") instanceof String raw && !raw.isBlank() ? 1.0 : parseScore;
            double traceScore = context.parsedOutput().containsKey("traceability")
                    || context.parsedOutput().containsKey("requirements")
                    || context.parsedOutput().containsKey("coverage") ? 1.0 : 0.6;
            double score = scoreTool.execute(List.of(parseScore, rawScore, traceScore));

            return Mono.just(AiAgentTestingSkillResult.success(
                    getName(),
                    score,
                    getSignals(),
                    score >= 0.8 ? "Ответ пригоден для ревью." : "Ответ требует дополнительного ревью.",
                    Map.of("parseScore", parseScore, "rawScore", rawScore, "traceScore", traceScore)
            ));
        } catch (Exception error) {
            return Mono.just(AiAgentTestingSkillResult.failure(getName(), error.getMessage()));
        }
    }
}
