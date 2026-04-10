package com.svedentsov.qa.agent.pipelines.security;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.security.domain.FuzzingTestGeneratorAgent;
import com.svedentsov.qa.agent.security.domain.PersonaGeneratorAgent;
import com.svedentsov.qa.agent.security.domain.RbacExtractorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class RbacFuzzingPipeline implements AgentPipeline {

    private final RbacExtractorAgent rbacExtractor;
    private final PersonaGeneratorAgent personaGenerator;
    private final FuzzingTestGeneratorAgent fuzzingTestGenerator;

    @Override
    public String getName() {
        return "rbac-fuzzing-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(rbacExtractor),
                List.of(personaGenerator),
                List.of(fuzzingTestGenerator)
        );
    }
}
