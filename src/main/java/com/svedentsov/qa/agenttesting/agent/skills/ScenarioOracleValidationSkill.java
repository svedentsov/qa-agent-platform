package com.svedentsov.qa.agenttesting.agent.skills;

import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingContext;
import com.svedentsov.qa.agenttesting.agent.tools.AiAgentTestingTool;
import com.svedentsov.qa.agenttesting.agent.tools.JsonShapeInspectionTool;
import com.svedentsov.qa.agenttesting.agent.tools.QualityScoreTool;
import com.svedentsov.qa.agenttesting.domain.model.AgentTestingDomain;
import com.svedentsov.qa.agenttesting.domain.model.QualitySignal;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class ScenarioOracleValidationSkill extends AbstractAiAgentTestingSkill {

    public static final String NAME = "scenario-oracle-validation";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Проверяет ответ агента относительно ожидаемого поведения сценария.";
    }

    @Override
    public AgentTestingDomain getDomain() {
        return AgentTestingDomain.QUALITY_GATE;
    }

    @Override
    public Set<QualitySignal> getSignals() {
        return Set.of(QualitySignal.ORACLE_MATCH, QualitySignal.SCHEMA_VALIDITY);
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(JsonShapeInspectionTool.NAME, QualityScoreTool.NAME);
    }

    @Override
    public Mono<AiAgentTestingSkillResult> execute(AiAgentTestingContext context, Map<String, AiAgentTestingTool<?, ?>> tools) {
        try {
            AiAgentTestingTool<JsonShapeInspectionTool.Input, JsonShapeInspectionTool.Output> shapeTool =
                    tool(tools, JsonShapeInspectionTool.NAME);
            AiAgentTestingTool<java.util.Collection<Double>, Double> scoreTool = tool(tools, QualityScoreTool.NAME);

            JsonShapeInspectionTool.Output shape = shapeTool.execute(
                    new JsonShapeInspectionTool.Input(context.expectedBehavior(), context.parsedOutput())
            );
            int expectedItems = number(context.expectedBehavior().get("requiredPositiveCases"));
            int actualItems = itemCount(context.parsedOutput());
            double countScore = expectedItems <= 0 ? 1.0 : Math.min(1.0, actualItems / (double) expectedItems);
            double score = scoreTool.execute(List.of(shape.score(), countScore));

            return Mono.just(AiAgentTestingSkillResult.success(
                    getName(),
                    score,
                    getSignals(),
                    shape.valid() ? "Ответ соответствует структуре сценарного оракула." : "В ответе отсутствуют ожидаемые ключи оракула.",
                    Map.of(
                            "shapeScore", shape.score(),
                            "countScore", countScore,
                            "expectedItems", expectedItems,
                            "actualItems", actualItems,
                            "issues", shape.issues()
                    )
            ));
        } catch (Exception error) {
            return Mono.just(AiAgentTestingSkillResult.failure(getName(), error.getMessage()));
        }
    }

    private int number(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    private int itemCount(Map<String, Object> output) {
        for (String key : List.of("testCases", "items", "draftItems", "cases")) {
            Object value = output.get(key);
            if (value instanceof List<?> list) {
                return list.size();
            }
        }
        return output.isEmpty() ? 0 : 1;
    }
}
