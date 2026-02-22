package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.testing.domain.SpecToTestGeneratorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class SpecToTestGenerationPipeline implements AgentPipeline {

    private final SpecToTestGeneratorAgent testGenerator;

    @Override
    public String getName() {
        return "spec-to-test-generation-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(List.of(testGenerator));
    }
}
