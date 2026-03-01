package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.tms.application.service.agents.ChecklistGeneratorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ChecklistGenerationPipeline implements AgentPipeline {

    private final ChecklistGeneratorAgent checklistGenerator;

    @Override
    public String getName() {
        return "checklist-generation-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(List.of(checklistGenerator));
    }
}
