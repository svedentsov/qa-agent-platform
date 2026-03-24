package com.svedentsov.rag.agent.pipelines.integration;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.scaffolding.CrossSystemNegotiatorAgent;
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
