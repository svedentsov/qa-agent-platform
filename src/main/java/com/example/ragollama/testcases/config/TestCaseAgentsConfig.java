package com.example.ragollama.testcases.config;

import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.testanalysis.domain.*;
import com.example.ragollama.testcases.application.service.agents.TestCaseAgentOrchestrator;
import com.example.ragollama.testcases.application.service.agents.TestCasePrioritizerAgent;
import com.example.ragollama.testcases.application.service.agents.TestCaseReviewerAgent;
import com.example.ragollama.testcases.application.service.agents.TestCaseSimilarityAgent;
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

    // L3 Specialists from testanalysis.domain
    private final AdversarialTesterAgent adversarialTesterAgent;
    private final TestCaseGeneratorAgent testCaseGeneratorAgent;
    private final TestDesignerAgent testDesignerAgent;
    private final TestDebtAnalyzerAgent testDebtAnalyzerAgent;
    private final RequirementTracerAgent requirementTracerAgent;
    private final TestVerifierAgent testVerifierAgent;
    private final TestPrioritizerAgent testPrioritizerAgent;

    // Existing agents from testcases package
    private final TestCaseReviewerAgent testCaseReviewerAgent;
    private final TestCaseSimilarityAgent testCaseSimilarityAgent;
    private final TestCasePrioritizerAgent testCasePrioritizerAgent;

    /**
     * Регистрирует всех агентов при готовности приложения.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void registerAgents() {
        log.info("Registering TestCase AI Agents...");

        // Register L3 Specialists from testanalysis.domain
        registerAgent(adversarialTesterAgent);
        registerAgent(testCaseGeneratorAgent);
        registerAgent(testDesignerAgent);
        registerAgent(testDebtAnalyzerAgent);
        registerAgent(requirementTracerAgent);
        registerAgent(testVerifierAgent);
        registerAgent(testPrioritizerAgent);

        // Register existing agents from testcases package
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