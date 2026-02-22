package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.testcases.application.service.TestCaseDraftAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Pipeline для генерации черновика тест-кейса.
 * Оборачивает TestCaseDraftAgent для использования через StaticPipelinePlanner.
 */
@Component
@RequiredArgsConstructor
public class TestCaseDraftPipeline implements AgentPipeline {

    private final TestCaseDraftAgent draftAgent;

    @Override
    public String getName() {
        return "test-case-draft-generator";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(draftAgent)
        );
    }
}
