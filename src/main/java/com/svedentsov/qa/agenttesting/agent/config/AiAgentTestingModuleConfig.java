package com.svedentsov.qa.agenttesting.agent.config;

import com.svedentsov.qa.agenttesting.agent.skills.AiAgentTestingSkillRegistry;
import com.svedentsov.qa.agenttesting.agent.tools.AiAgentTestingToolRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;

@Slf4j
@Configuration
@RequiredArgsConstructor
public class AiAgentTestingModuleConfig {

    private final AiAgentTestingToolRegistry toolRegistry;
    private final AiAgentTestingSkillRegistry skillRegistry;

    @EventListener(ApplicationReadyEvent.class)
    public void logRegistryState() {
        log.info("AI Agent Testing module ready. Tools: {}, Skills: {}", toolRegistry.all().size(), skillRegistry.all().size());
        long readySkills = skillRegistry.getSkillInfoList().stream().filter(AiAgentTestingSkillRegistry.SkillInfo::isReady).count();
        long totalSkills = skillRegistry.getSkillInfoList().size();
        long invalidSkills = totalSkills - readySkills;

        if (invalidSkills > 0) {
            log.warn("AI Agent Testing detected {} skills with missing tool dependencies", invalidSkills);
            skillRegistry.getSkillInfoList().stream()
                    .filter(info -> !info.isReady())
                    .forEach(info -> log.warn(
                            "Skill '{}' missing tools: {} (required: {})",
                            info.name(),
                            info.missingTools(),
                            info.requiredTools()
                    ));
        }
        log.info("AI Agent Testing skills ready: {} / {}", readySkills, totalSkills);
    }
}
