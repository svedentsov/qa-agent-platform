package com.svedentsov.qa.orchestration.runtime.workspace;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentTaskWorkspaceRoutePipelineTest {

    private final AgentRuntimeIntentClassifier intentClassifier = new AgentRuntimeIntentClassifier();
    private final AgentTaskWorkspaceRouteFactory routeFactory =
            new AgentTaskWorkspaceRouteFactory(intentClassifier, new AgentTaskWorkspaceRouteCatalog());
    private final AgentTaskWorkspaceRouteLifecycleService lifecycleService =
            new AgentTaskWorkspaceRouteLifecycleService();
    private final AgentTaskWorkspaceRouteSnapshotMapper snapshotMapper = new AgentTaskWorkspaceRouteSnapshotMapper();

    @Test
    void recommendsTestDataOperationsRouteWithPrivacyRagBindingAndQualityGate() {
        AgentTaskWorkspace workspace = workspace(
                "Подготовь тестовые данные для оплаты: синтетический датасет, маскирование PII, "
                        + "DP-набор с privacy budget, RAG test data со шумными и multi-turn запросами, "
                        + "привязка к автотестам, сводка качества и диаграммы."
        );

        AgentTaskWorkspaceRoute route = routeFactory.recommend(workspace, null, Map.of("source", "test"), Instant.now());

        assertThat(route.title()).isEqualTo("Безопасная подготовка тестовых данных");
        assertThat(route.primaryAgentId()).isEqualTo("test-data-lifecycle-planner");
        assertThat(route.completionGate())
                .containsEntry("intent", "TEST_DATA_OPERATIONS")
                .containsEntry("taskDomain", "QA_ANALYTICS")
                .containsEntry("requiresCodexBrowserUiProof", false);
        assertThat(route.steps())
                .extracting(AgentTaskWorkspaceRouteStep::agentId)
                .containsExactly(
                        "test-data-lifecycle-planner",
                        "test-data-safe-provisioner",
                        "test-data-restricted-issuer",
                        "test-data-cleanup-worker",
                        "test-data-lifecycle-gate"
                );
        assertThat(route.outcome().resultItems())
                .anySatisfy(item -> assertThat(item).contains("Проверенный план"))
                .anySatisfy(item -> assertThat(item).contains("Ограниченная выдача"))
                .anySatisfy(item -> assertThat(item).contains("Квитанция удаления"));
        assertThat(route.outcome().evidenceRequirements())
                .anySatisfy(item -> assertThat(item).contains("строки данных"));
    }

    @Test
    void recommendsPortfolioStrategyRouteWithMetricsFeedbackRoiAndInitiatives() {
        AgentTaskWorkspace workspace = workspace(
                "Подготовь стратегический план на квартал по всем проектам: собери DORA, cycle time из Jira, "
                        + "PR метрики из Git, cloud cost, CPU/memory, баг-тренды, фидбек пользователей, "
                        + "feature gap с конкурентом, рассчитай ROI и предложи инициативы."
        );

        AgentTaskWorkspaceRoute route = routeFactory.recommend(workspace, null, Map.of("source", "test"), Instant.now());

        assertThat(route.title()).isEqualTo("Маршрут стратегической аналитики портфеля");
        assertThat(route.primaryAgentId()).isEqualTo("executive-governor");
        assertThat(route.completionGate())
                .containsEntry("intent", "PORTFOLIO_STRATEGY")
                .containsEntry("taskDomain", "QA_ANALYTICS")
                .containsEntry("requiresCodexBrowserUiProof", false);
        assertThat(route.steps())
                .extracting(AgentTaskWorkspaceRouteStep::agentId)
                .containsExactly(
                        "executive-governor",
                        "jira-metrics-fetcher",
                        "git-metrics-fetcher",
                        "cicd-metrics-fetcher",
                        "cloud-cost-fetcher",
                        "metrics-fetcher",
                        "engineering-velocity-governor",
                        "bug-pattern-detector",
                        "defect-trend-miner",
                        "defect-economics-modeler",
                        "user-feedback-fetcher",
                        "user-feedback-clusterer",
                        "federated-insights",
                        "feature-gap-analyzer",
                        "product-portfolio-strategist",
                        "roi-synthesizer",
                        "sprint-planner",
                        "strategic-initiative-planner",
                        "test-quality-gate"
                );
        assertThat(route.outcome().resultItems())
                .anySatisfy(item -> assertThat(item).contains("Jira"))
                .anySatisfy(item -> assertThat(item).contains("ROI"))
                .anySatisfy(item -> assertThat(item).contains("квартальный план"));
    }

    @Test
    void completesRouteAndPreservesSnapshotWithoutRouteServiceFacade() {
        AgentTaskWorkspace workspace = workspace("Напиши JUnit 5 unit-тесты для сервиса оплаты.");
        AgentTaskWorkspaceRoute route = routeFactory.recommend(workspace, null, Map.of("lock", "frozen"), Instant.now());
        AgentTaskWorkspaceRoute restored = snapshotMapper.fromJson(snapshotMapper.toJson(route));

        assertThat(lifecycleService.completed(restored)).isFalse();
        assertThat(restored.runId()).isNull();
        assertThat(restored.finishedAt()).isNull();
        assertThat(restored.steps())
                .allSatisfy(step -> assertThat(step.evidence()).isEmpty());
        assertThat(snapshotMapper.toMap(restored)).containsEntry("status", "RECOMMENDED");
    }

    @Test
    void classifiesExplanationAsDirectAnswerAndActionAsTestDataRoute() {
        AgentRuntimeIntentClassification explanation = intentClassifier.classify("Что такое окружение в агентском режиме?");
        AgentRuntimeIntentClassification action = intentClassifier.classify(
                "Подготовь тестовые данные: синтетический датасет, маскирование PII и RAG test data."
        );

        assertThat(explanation.requiresRoute()).isFalse();
        assertThat(action.requiresRoute()).isTrue();
        assertThat(action.routeKey()).isEqualTo("TEST_DATA_OPERATIONS");
    }

    private AgentTaskWorkspace workspace(String title) {
        AgentTaskWorkspace workspace = new AgentTaskWorkspace();
        workspace.setId(UUID.randomUUID());
        workspace.setTaskTitle(title);
        workspace.setRepoRoot("C:/repo");
        workspace.setWorktreePath("C:/repo/.agent-worktrees/test");
        workspace.setBaseRef("HEAD");
        workspace.setBranchName("agent/wt-test");
        return workspace;
    }
}
