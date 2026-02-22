package com.example.ragollama.agent.pipelines.cicd;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.scaffolding.CompilerAgent;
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
