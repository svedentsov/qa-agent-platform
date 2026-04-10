package com.svedentsov.qa.agent.pipelines.analytics;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.buganalysis.domain.BugDuplicateDetectorAgent;
import com.svedentsov.qa.agent.buganalysis.domain.BugReportSummarizerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class BugReportingAssistancePipeline implements AgentPipeline {

    private final BugReportSummarizerAgent summarizerAgent;
    private final BugDuplicateDetectorAgent duplicateDetectorAgent;

    @Override
    public String getName() {
        return "bug-reporting-assistance-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(summarizerAgent),
                List.of(duplicateDetectorAgent)
        );
    }
}
