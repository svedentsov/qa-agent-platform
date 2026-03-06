package com.example.ragollama.tms.config;

import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.tms.application.service.agents.SkillBasedAgent;
import com.example.ragollama.tms.application.service.agents.TestCaseAgentOrchestrator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;

import java.util.Map;

/**
 * Конфигурация для автоматической регистрации AI-агентов.
 * <p>
 * При старте приложения:
 * - Находит все бины, реализующие QaAgent, и регистрирует их в Orchestrator
 * <p>
 * ВАЖНО: Регистрация Skills выполняется в AgentToolsConfig.
 * Здесь только регистрация Agents.
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class TestCaseAgentsConfig {

    private final TestCaseAgentOrchestrator orchestrator;
    private final ApplicationContext applicationContext;

    /**
     * Автоматически регистрирует всех агентов при готовности приложения.
     * Выполняется после AgentToolsConfig.registerSkills()
     */
    @EventListener(ApplicationReadyEvent.class)
    @Order(4)  // AGENT_REGISTRATION - после Skills
    public void registerAgentsAndSkills() {
        registerAgents();
    }

    /**
     * Регистрирует всех агентов, реализующих QaAgent.
     */
    private void registerAgents() {
        log.info("Starting automatic agent registration...");

        Map<String, QaAgent> agents = applicationContext.getBeansOfType(QaAgent.class);

        int registered = 0;
        for (Map.Entry<String, QaAgent> entry : agents.entrySet()) {
            try {
                QaAgent agent = entry.getValue();

                // Register SkillBasedAgent instances - they require proper skill/tool registries
                if (agent instanceof SkillBasedAgent) {
                    // SkillBasedAgent already has skills/tools injected via constructor
                    // Skills will be populated by AgentToolsConfig before this runs
                    orchestrator.registerAgent(agent);
                    registered++;
                    log.debug("Registered SkillBasedAgent: {} -> {}", entry.getKey(), agent.getName());
                } else {
                    // Fallback: регистрируем legacy QaAgent как есть
                    // Они не будут иметь доступа к Skills/Tools, но сохранят функциональность
                    orchestrator.registerAgent(agent);
                    registered++;
                    log.info("Registered legacy agent (no Skills): {} -> {}", entry.getKey(), agent.getName());
                }
            } catch (Exception e) {
                log.error("Failed to register agent: {}", entry.getKey(), e);
            }
        }

        log.info("Agent registration complete. Registered {} agents", registered);
    }
}
