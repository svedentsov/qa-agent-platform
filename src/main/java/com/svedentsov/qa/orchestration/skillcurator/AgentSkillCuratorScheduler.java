package com.svedentsov.qa.orchestration.skillcurator;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Фоновый Curator, который создает только proposals и не пишет напрямую в skill library.
 */
@Component
@RequiredArgsConstructor
@Slf4j
class AgentSkillCuratorScheduler {

    private final AgentSkillCuratorService curatorService;
    private final AgentSkillCuratorProperties properties;
    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor;

    @Scheduled(cron = "${app.agent-skill-curator.cron:0 17 * * * *}")
    void run() {
        if (!properties.isEnabled() || !properties.isBackgroundEnabled()) {
            return;
        }
        backgroundSupervisor.launch(
                "agent-skill-curator",
                curatorService.runBackgroundCurator()
                        .doOnNext(report -> log.info(
                                "Agent Skill Curator background run finished: scanned={}, candidates={}, proposals={}",
                                report.scanned(), report.candidatesCreated(), report.proposalsCreated()))
                        .then()
        );
    }
}
