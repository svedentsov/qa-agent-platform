package com.example.ragollama.iac;

import com.example.ragollama.agent.jira.domain.JiraTicketCreatorAgent;
import com.example.ragollama.agent.security.domain.SastAgent;
import com.example.ragollama.iac.strategies.JiraActivationStrategy;
import com.example.ragollama.iac.strategies.KnowledgeIntegrationActivationStrategy;
import com.example.ragollama.iac.strategies.ResearcherActivationStrategy;
import com.example.ragollama.iac.strategies.SastActivationStrategy;
import com.example.ragollama.prometheus.KnowledgeIntegrationAgent;
import com.example.ragollama.prometheus.ResearcherAgent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Конфигурационный класс для декларативного создания "оживленных" агентов.
 */
@Configuration
public class AutonomousAgentsConfig {

    /**
     * Создает "оживленную" версию SAST-агента.
     *
     * @param sastAgent  сам агент
     * @param blackboard сервис "доски"
     * @param strategy   стратегия активации
     * @return обертка-декоратор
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
     *
     * @param jiraAgent  сам агент
     * @param blackboard сервис "доски"
     * @param strategy   стратегия активации
     * @return обертка-декоратор
     */
    @Bean
    public AutonomousAgentWrapper autonomousJiraAgent(
            JiraTicketCreatorAgent jiraAgent,
            BlackboardService blackboard,
            JiraActivationStrategy strategy) {
        return new AutonomousAgentWrapper(jiraAgent, blackboard, strategy);
    }

    /**
     * Создает "оживленную" версию агента-исследователя.
     *
     * @param researcherAgent сам агент
     * @param blackboard      сервис "доски"
     * @param strategy        стратегия активации
     * @return обертка-декоратор
     */
    @Bean
    public AutonomousAgentWrapper autonomousResearcherAgent(
            ResearcherAgent researcherAgent,
            BlackboardService blackboard,
            ResearcherActivationStrategy strategy) {
        return new AutonomousAgentWrapper(researcherAgent, blackboard, strategy);
    }

    /**
     * Создает "оживленную" версию агента-интегратора знаний.
     *
     * @param integrationAgent сам агент
     * @param blackboard       сервис "доски"
     * @param strategy         стратегия активации
     * @return обертка-декоратор
     */
    @Bean
    public AutonomousAgentWrapper autonomousKnowledgeIntegrationAgent(
            KnowledgeIntegrationAgent integrationAgent,
            BlackboardService blackboard,
            KnowledgeIntegrationActivationStrategy strategy) {
        return new AutonomousAgentWrapper(integrationAgent, blackboard, strategy);
    }
}
