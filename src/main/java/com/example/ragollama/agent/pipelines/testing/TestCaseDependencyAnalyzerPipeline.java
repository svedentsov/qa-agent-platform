package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.tms.application.service.agents.TestCaseDependencyAnalyzerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Pipeline для анализа зависимостей между тест-кейсами.
 * Оборачивает TestCaseDependencyAnalyzerAgent для использования через StaticPipelinePlanner.
 */
@Component
@RequiredArgsConstructor
public class TestCaseDependencyAnalyzerPipeline implements AgentPipeline {

    private final TestCaseDependencyAnalyzerAgent dependencyAnalyzerAgent;

    @Override
    public String getName() {
        return "test-case-dependency-analyzer";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(dependencyAnalyzerAgent)
        );
    }
}
