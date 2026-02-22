package com.example.ragollama.agent.pipelines.cicd;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.git.domain.ReleaseNotesWriterAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ReleaseNotesGenerationPipeline implements AgentPipeline {

    private final ReleaseNotesWriterAgent releaseNotesWriterAgent;

    @Override
    public String getName() {
        return "release-notes-generation-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(releaseNotesWriterAgent)
        );
    }
}
