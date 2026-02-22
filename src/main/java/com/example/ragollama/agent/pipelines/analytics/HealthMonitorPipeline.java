package com.example.ragollama.agent.pipelines.analytics;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.autonomy.AutonomousMaintenanceAgent;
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
