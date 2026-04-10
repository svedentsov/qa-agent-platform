package com.svedentsov.qa.agent.pipelines.cicd;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.scaffolding.CompilerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class BuildPipeline implements AgentPipeline {

    private final CompilerAgent compilerAgent;

    @Override
    public String getName() {
        return "build-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(compilerAgent)
        );
    }
}
