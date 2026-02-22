package com.example.ragollama.agent.pipelines.integration;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.testanalysis.domain.TestPrioritizerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class GithubPrPipeline implements AgentPipeline {

    private final TestPrioritizerAgent prioritizerAgent;

    @Override
    public String getName() {
        return "github-pr-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(prioritizerAgent)
        );
    }
}
