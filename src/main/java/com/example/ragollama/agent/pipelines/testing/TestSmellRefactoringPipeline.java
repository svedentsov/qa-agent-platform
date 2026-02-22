package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.testanalysis.domain.TestSmellRefactorerAgent;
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
