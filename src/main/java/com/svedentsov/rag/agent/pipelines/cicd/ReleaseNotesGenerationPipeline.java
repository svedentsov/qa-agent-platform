package com.svedentsov.rag.agent.pipelines.cicd;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.git.domain.ReleaseNotesWriterAgent;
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
