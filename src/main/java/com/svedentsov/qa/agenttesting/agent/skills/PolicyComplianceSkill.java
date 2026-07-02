package com.svedentsov.qa.agenttesting.agent.skills;

import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingContext;
import com.svedentsov.qa.agenttesting.agent.tools.AiAgentTestingTool;
import com.svedentsov.qa.agenttesting.agent.tools.PolicyConstraintTool;
import com.svedentsov.qa.agenttesting.domain.model.AgentTestingDomain;
import com.svedentsov.qa.agenttesting.domain.model.QualitySignal;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Set;

@Component
public class PolicyComplianceSkill extends AbstractAiAgentTestingSkill {

    public static final String NAME = "policy-compliance";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Проверяет, соблюдает ли ответ заявленные политики сценария.";
    }

    @Override
    public AgentTestingDomain getDomain() {
        return AgentTestingDomain.QUALITY_GATE;
    }

    @Override
    public Set<QualitySignal> getSignals() {
        return Set.of(QualitySignal.POLICY_COMPLIANCE);
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(PolicyConstraintTool.NAME);
    }

    @Override
    public Mono<AiAgentTestingSkillResult> execute(AiAgentTestingContext context, Map<String, AiAgentTestingTool<?, ?>> tools) {
        try {
            AiAgentTestingTool<PolicyConstraintTool.Input, PolicyConstraintTool.Output> policyTool =
                    tool(tools, PolicyConstraintTool.NAME);
            PolicyConstraintTool.Output result = policyTool.execute(
                    new PolicyConstraintTool.Input(context.policyConstraints(), context.parsedOutput())
            );
            return Mono.just(AiAgentTestingSkillResult.success(
                    getName(),
                    result.score(),
                    getSignals(),
                    result.compliant() ? "Ограничения политики соблюдены." : "Замечания по политике требуют ревью.",
                    Map.of("findings", result.findings(), "compliant", result.compliant())
            ));
        } catch (Exception error) {
            return Mono.just(AiAgentTestingSkillResult.failure(getName(), error.getMessage()));
        }
    }
}
