package com.example.ragollama.agent.pipelines.security;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.security.domain.AuthTestBuilderAgent;
import com.example.ragollama.agent.security.domain.RbacExtractorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class AuthTestGenerationPipeline implements AgentPipeline {

    private final RbacExtractorAgent rbacExtractor;
    private final AuthTestBuilderAgent testBuilder;

    @Override
    public String getName() {
        return "auth-test-generation-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(rbacExtractor),
                List.of(testBuilder)
        );
    }
}
