package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.testcases.application.service.agents.TestCaseReviewerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Pipeline для AI-ревью тест-кейса.
 * Оборачивает TestCaseReviewerAgent для использования через StaticPipelinePlanner.
 */
@Component
@RequiredArgsConstructor
public class TestCaseReviewerPipeline implements AgentPipeline {

    private final TestCaseReviewerAgent reviewerAgent;

    @Override
    public String getName() {
        return "test-case-reviewer";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(reviewerAgent)
        );
    }
}
