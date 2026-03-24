package com.svedentsov.rag.agent.pipelines.testing;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.testanalysis.domain.TestSmellRefactorerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class TestSmellRefactoringPipeline implements AgentPipeline {

    private final TestSmellRefactorerAgent refactorerAgent;

    @Override
    public String getName() {
        return "test-smell-refactoring-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(List.of(refactorerAgent));
    }
}
