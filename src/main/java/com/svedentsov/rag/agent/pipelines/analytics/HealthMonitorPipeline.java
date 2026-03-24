package com.svedentsov.rag.agent.pipelines.analytics;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.autonomy.AutonomousMaintenanceAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class HealthMonitorPipeline implements AgentPipeline {

    private final AutonomousMaintenanceAgent maintenanceAgent;

    @Override
    public String getName() {
        return "health-monitor-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(maintenanceAgent)
        );
    }
}
