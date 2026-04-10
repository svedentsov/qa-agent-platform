package com.svedentsov.qa.agent.pipelines.testing;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.testanalysis.domain.TestMentorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class TestMentorPipeline implements AgentPipeline {

    private final TestMentorAgent mentorAgent;

    @Override
    public String getName() {
        return "test-mentor-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(List.of(mentorAgent));
    }
}
