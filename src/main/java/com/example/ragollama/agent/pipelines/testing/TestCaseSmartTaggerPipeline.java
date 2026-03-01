package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.tms.application.service.agents.TestCaseSmartTaggerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Pipeline для получения умных тегов для тест-кейса.
 * Оборачивает TestCaseSmartTaggerAgent для использования через StaticPipelinePlanner.
 */
@Component
@RequiredArgsConstructor
public class TestCaseSmartTaggerPipeline implements AgentPipeline {

    private final TestCaseSmartTaggerAgent smartTaggerAgent;

    @Override
    public String getName() {
        return "test-case-smart-tagger";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(smartTaggerAgent)
        );
    }
}
