package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.integrations.domain.ConfluenceFetcherAgent;
import com.example.ragollama.tms.application.service.agents.TestCaseGeneratorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ConfluenceTestGenerationPipeline implements AgentPipeline {

    private final ConfluenceFetcherAgent fetcherAgent;
    private final TestCaseGeneratorAgent generatorAgent;

    @Override
    public String getName() {
        return "confluence-test-generation-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(fetcherAgent),
                List.of(generatorAgent)
        );
    }
}
