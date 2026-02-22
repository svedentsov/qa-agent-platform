package com.example.ragollama.agent.pipelines.testing;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.testanalysis.domain.TestFlakyDetectorAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class FlakyTestDetectionPipeline implements AgentPipeline {

    private final TestFlakyDetectorAgent flakyDetector;

    @Override
    public String getName() {
        return "flaky-test-detection-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(flakyDetector)
        );
    }
}
