package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.tms.application.service.agents.UniversalTestCaseSimilarityAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Pipeline для анализа схожести тест-кейсов.
 * Оборачивает UniversalTestCaseSimilarityAgent для использования через StaticPipelinePlanner.
 */
@Component
@RequiredArgsConstructor
public class TestCaseSimilarityPipeline implements AgentPipeline {

    private final UniversalTestCaseSimilarityAgent similarityAgent;

    @Override
    public String getName() {
        return "test-case-similarity";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(similarityAgent)
        );
    }
}
