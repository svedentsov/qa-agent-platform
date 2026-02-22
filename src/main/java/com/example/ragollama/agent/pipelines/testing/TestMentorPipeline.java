package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.testanalysis.domain.TestMentorAgent;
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
