package com.example.ragollama.testcases.config;

import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.testanalysis.domain.*;
import com.example.ragollama.testcases.application.service.agents.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;

/**
 * Конфигурация для регистрации AI-агентов тест-кейсов.
 * Автоматически регистрирует всех агентов при запуске приложения.
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class TestCaseAgentsConfig {

    private final TestCaseAgentOrchestrator orchestrator;

    // L3 Specialists
    private final AdversarialTesterAgent adversarialTesterAgent;
    private final TestCoverageAnalyzerAgent testCoverageAnalyzerAgent;
    private final TestCaseGeneratorAgent testCaseGeneratorAgent;
    private final TestDesignerAgent testDesignerAgent;
    private final TestCaseClusteringAgent testCaseClusteringAgent;
    private final TestDebtAnalyzerAgent testDebtAnalyzerAgent;
    private final RequirementTracerAgent requirementTracerAgent;

    // L4 Orchestrators
    private final TestCaseQualityGateAgent testCaseQualityGateAgent;

    // Existing agents
    private final TestCaseReviewerAgent testCaseReviewerAgent;
    private final TestCaseSimilarityAgent testCaseSimilarityAgent;
    private final TestCasePrioritizerAgent testCasePrioritizerAgent;

    /**
     * Регистрирует всех агентов при готовности приложения.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void registerAgents() {
        log.info("Registering TestCase AI Agents...");

        // Register L3 Specialists
        registerAgent(adversarialTesterAgent);
        registerAgent(testCoverageAnalyzerAgent);
        registerAgent(testCaseGeneratorAgent);
        registerAgent(testDesignerAgent);
        registerAgent(testCaseClusteringAgent);
        registerAgent(testDebtAnalyzerAgent);
        registerAgent(requirementTracerAgent);

        // Register L4 Orchestrators
        registerAgent(testCaseQualityGateAgent);

        // Register existing agents
        registerAgent(testCaseReviewerAgent);
        registerAgent(testCaseSimilarityAgent);
        registerAgent(testCasePrioritizerAgent);

        log.info("TestCase AI Agents registration completed");
    }

    private void registerAgent(QaAgent agent) {
        try {
            orchestrator.registerAgent(agent);
            log.debug("Registered agent: {}", agent.getName());
        } catch (Exception e) {
            log.error("Failed to register agent: {}", agent.getName(), e);
        }
    }
}