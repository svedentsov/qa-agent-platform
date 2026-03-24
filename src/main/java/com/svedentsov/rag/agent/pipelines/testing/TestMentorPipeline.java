package com.svedentsov.rag.agent.pipelines.testing;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.testanalysis.domain.TestMentorAgent;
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
