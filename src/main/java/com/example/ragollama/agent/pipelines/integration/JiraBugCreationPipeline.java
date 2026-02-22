package com.example.ragollama.agent.pipelines.integration;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.buganalysis.domain.BugDuplicateDetectorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class JiraBugCreationPipeline implements AgentPipeline {

    private final BugDuplicateDetectorAgent duplicateDetector;

    @Override
    public String getName() {
        return "jira-bug-creation-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(duplicateDetector)
        );
    }
}
