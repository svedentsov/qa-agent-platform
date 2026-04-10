package com.svedentsov.qa.agent.pipelines.testing;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.evaluation.domain.FeedbackToTestAgent;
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
