package com.example.ragollama.agent.autonomy;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentOrchestratorService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.health-monitor.scheduler.enabled", havingValue = "true")
public class HealthMonitorScheduler {

    private final AgentOrchestratorService orchestratorService;

    @Scheduled(cron = "${app.health-monitor.scheduler.cron}")
    public void runAutonomousHealthCheck() {
        log.info("Планировщик запускает автономный аудит здоровья проекта...");
        orchestratorService.invoke("health-monitor-pipeline", new AgentContext(Map.of("days", 30)))
                .subscribe(
                        result -> log.info("Автономный аудит здоровья проекта успешно завершен."),
                        ex -> log.error("Автономный аудит здоровья проекта завершился с ошибкой.", ex)
                );
    }
}
