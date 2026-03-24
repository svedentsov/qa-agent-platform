package com.svedentsov.rag.agent.pipelines.security;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.security.domain.AuthTestBuilderAgent;
import com.svedentsov.rag.agent.security.domain.RbacExtractorAgent;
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
