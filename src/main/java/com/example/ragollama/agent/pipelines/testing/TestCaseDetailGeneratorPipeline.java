package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.testcases.application.service.TestCaseDetailAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Pipeline для детализации тест-кейсов из черновика чек-листа.
 * Оборачивает TestCaseDetailAgent для использования через StaticPipelinePlanner.
 */
@Component
@RequiredArgsConstructor
public class TestCaseDetailGeneratorPipeline implements AgentPipeline {

    private final TestCaseDetailAgent detailAgent;

    @Override
    public String getName() {
        return "test-case-detail-generator";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(detailAgent)
        );
    }
}
