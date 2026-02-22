package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.evaluation.domain.FeedbackToTestAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class FeedbackToTestPipeline implements AgentPipeline {

    private final FeedbackToTestAgent feedbackToTestAgent;

    @Override
    public String getName() {
        return "feedback-to-test-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(feedbackToTestAgent)
        );
    }
}
