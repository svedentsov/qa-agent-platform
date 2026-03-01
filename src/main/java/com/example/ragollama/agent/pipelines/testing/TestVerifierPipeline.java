package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.tms.application.service.agents.TestVerifierAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class TestVerifierPipeline implements AgentPipeline {

    private final TestVerifierAgent verifierAgent;

    @Override
    public String getName() {
        return "test-verifier-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(List.of(verifierAgent));
    }
}
