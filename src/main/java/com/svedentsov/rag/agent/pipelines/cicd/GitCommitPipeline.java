package com.svedentsov.rag.agent.pipelines.cicd;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.scaffolding.GitCommitAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class GitCommitPipeline implements AgentPipeline {

    private final GitCommitAgent gitCommitAgent;

    @Override
    public String getName() {
        return "git-commit-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(gitCommitAgent)
        );
    }
}
