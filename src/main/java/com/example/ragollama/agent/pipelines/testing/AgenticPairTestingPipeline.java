package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.testanalysis.domain.AdversarialTesterAgent;
import com.example.ragollama.tms.application.service.agents.TestDesignerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class AgenticPairTestingPipeline implements AgentPipeline {

    private final TestDesignerAgent testDesignerAgent;
    private final AdversarialTesterAgent adversarialTesterAgent;

    @Override
    public String getName() {
        return "agentic-pair-testing-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(testDesignerAgent),
                List.of(adversarialTesterAgent)
        );
    }
}
