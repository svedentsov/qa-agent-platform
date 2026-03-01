package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.analytics.domain.ImpactAnalyzerAgent;
import com.example.ragollama.agent.git.domain.GitInspectorAgent;
import com.example.ragollama.tms.application.service.agents.ChecklistBuilderAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ChecklistBuildingPipeline implements AgentPipeline {

    private final GitInspectorAgent gitInspector;
    private final ImpactAnalyzerAgent impactAnalyzer;
    private final ChecklistBuilderAgent checklistBuilder;

    @Override
    public String getName() {
        return "checklist-building-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(gitInspector, impactAnalyzer),
                List.of(checklistBuilder)
        );
    }
}
