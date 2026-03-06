package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.tms.application.service.agents.UniversalTestCaseGeneratorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class TestCaseGenerationPipeline implements AgentPipeline {

    private final UniversalTestCaseGeneratorAgent testCaseGenerator;

    @Override
    public String getName() {
        return "test-case-generation-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(testCaseGenerator)
        );
    }
}
