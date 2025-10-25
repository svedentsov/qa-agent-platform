package com.example.ragollama.iac;

import com.example.ragollama.agent.jira.domain.JiraTicketCreatorAgent;
import com.example.ragollama.agent.security.domain.SastAgent;
import com.example.ragollama.iac.strategies.JiraActivationStrategy;
import com.example.ragollama.iac.strategies.SastActivationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Конфигурационный класс для декларативного создания "оживленных" агентов.
 */
@Configuration
public class AutonomousAgentsConfig {

    /**
     * Создает "оживленную" версию SAST-агента.
     */
    @Bean
    public AutonomousAgentWrapper autonomousSastAgent(
            SastAgent sastAgent,
            BlackboardService blackboard,
            SastActivationStrategy strategy) {
        return new AutonomousAgentWrapper(sastAgent, blackboard, strategy);
    }

    /**
     * Создает "оживленную" версию агента для создания Jira-тикетов.
     */
    @Bean
    public AutonomousAgentWrapper autonomousJiraAgent(
            JiraTicketCreatorAgent jiraAgent,
            BlackboardService blackboard,
            JiraActivationStrategy strategy) {
        return new AutonomousAgentWrapper(jiraAgent, blackboard, strategy);
    }
}
