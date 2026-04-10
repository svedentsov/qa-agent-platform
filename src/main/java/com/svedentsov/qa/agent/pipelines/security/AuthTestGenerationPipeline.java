package com.svedentsov.qa.agent.pipelines.security;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.security.domain.AuthTestBuilderAgent;
import com.svedentsov.qa.agent.security.domain.RbacExtractorAgent;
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
