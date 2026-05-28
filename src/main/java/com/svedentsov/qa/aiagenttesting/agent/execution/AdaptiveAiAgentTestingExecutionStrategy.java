package com.svedentsov.qa.aiagenttesting.agent.execution;

import com.svedentsov.qa.aiagenttesting.agent.core.AiAgentTestingContext;
import com.svedentsov.qa.aiagenttesting.agent.core.AiAgentTestingExecutionReport;
import com.svedentsov.qa.aiagenttesting.agent.skills.BaselineRegressionSkill;
import com.svedentsov.qa.aiagenttesting.agent.skills.OutputQualityAssessmentSkill;
import com.svedentsov.qa.aiagenttesting.agent.skills.PolicyComplianceSkill;
import com.svedentsov.qa.aiagenttesting.agent.skills.RiskSignalSynthesisSkill;
import com.svedentsov.qa.aiagenttesting.agent.skills.ScenarioOracleValidationSkill;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;

@Component
public class AdaptiveAiAgentTestingExecutionStrategy extends AbstractAiAgentTestingExecutionStrategy {

    private final SequentialAiAgentTestingExecutionStrategy delegate;

    public AdaptiveAiAgentTestingExecutionStrategy(SequentialAiAgentTestingExecutionStrategy delegate) {
        this.delegate = delegate;
    }

    @Override
    public AiAgentTestingExecutionMode getMode() {
        return AiAgentTestingExecutionMode.ADAPTIVE;
    }

    @Override
    public Mono<AiAgentTestingExecutionReport> execute(AiAgentTestingContext context, AiAgentTestingExecutionPlan plan) {
        List<String> skillNames = plan.skillNames().isEmpty() ? adaptiveSkills(context) : plan.skillNames();
        return delegate.execute(context, new AiAgentTestingExecutionPlan(AiAgentTestingExecutionMode.SEQUENTIAL, skillNames, plan.failFast()))
                .map(report -> report(AiAgentTestingExecutionMode.ADAPTIVE, report.results()));
    }

    private List<String> adaptiveSkills(AiAgentTestingContext context) {
        List<String> skills = new ArrayList<>();
        skills.add(ScenarioOracleValidationSkill.NAME);
        skills.add(PolicyComplianceSkill.NAME);
        skills.add(OutputQualityAssessmentSkill.NAME);
        if (!context.baseline().isEmpty()) {
            skills.add(BaselineRegressionSkill.NAME);
        }
        skills.add(RiskSignalSynthesisSkill.NAME);
        return skills;
    }
}
