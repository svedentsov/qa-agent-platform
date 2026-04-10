package com.svedentsov.qa.agent.pipelines.analytics;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.autonomy.AutonomousMaintenanceAgent;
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
