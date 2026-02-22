package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.testcases.application.service.agents.TestCasePrioritizerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Pipeline для определения приоритета тест-кейса.
 * Оборачивает TestCasePrioritizerAgent для использования через StaticPipelinePlanner.
 */
@Component
@RequiredArgsConstructor
public class TestCasePrioritizerPipeline implements AgentPipeline {

    private final TestCasePrioritizerAgent prioritizerAgent;

    @Override
    public String getName() {
        return "test-case-prioritizer";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(prioritizerAgent)
        );
    }
}
