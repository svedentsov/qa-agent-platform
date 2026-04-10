package com.svedentsov.qa.agent.pipelines.integration;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.scaffolding.CrossSystemNegotiatorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class CrossSystemNegotiationPipeline implements AgentPipeline {

    private final CrossSystemNegotiatorAgent negotiatorAgent;

    @Override
    public String getName() {
        return "cross-system-negotiation-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(negotiatorAgent)
        );
    }
}
