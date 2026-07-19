package com.svedentsov.qa.orchestration.runtime.workspace.route;

import com.svedentsov.qa.orchestration.runtime.workspace.AgentRuntimeIntentClassifier;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskRuntimeProfileSnapshot;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspace;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRoute;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteCatalog;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteFactory;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteSnapshotMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentTaskWorkspaceTypedRouteFactoryTest {
    private final WorkspaceRouteCatalog catalog = new WorkspaceRouteCatalog();
    private final WorkspaceRouteDefinitionValidator validator = new WorkspaceRouteDefinitionValidator();
    private final RouteDefinitionHasher hasher = new RouteDefinitionHasher();
    private final AgentTaskWorkspaceRouteFactory factory = new AgentTaskWorkspaceRouteFactory(
        new AgentRuntimeIntentClassifier(),
        new AgentTaskWorkspaceRouteCatalog(),
        catalog,
        validator,
        hasher
    );

    @Test
    void ordinaryQuestionDoesNotReceiveExecutableRoute() {
        AgentTaskWorkspaceRoute route = factory.recommend(
            workspace("Что такое регрессионное тестирование?"), null, Map.of(), Instant.parse("2026-01-01T00:00:00Z")
        );

        assertThat(route.steps()).isEmpty();
        assertThat(route.primaryAgentId()).isEmpty();
        assertThat(route.definition().integrity()).isEqualTo(RouteDefinitionIntegrity.NOT_APPLICABLE);
        assertThat(route.completionGate())
            .containsEntry("executionAllowed", false)
            .containsEntry("executionState", "NOT_REQUIRED");
    }

    @Test
    void classifierAndFactoryCoverAllSevenJourneysWithVerifiedSnapshots() {
        Map<WorkspaceJourney, String> examples = Map.of(
            WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS, "Создай тест-кейсы по требованиям и критериям приёмки",
            WorkspaceJourney.J2_IMPACT_REGRESSION, "Проанализируй git diff и подбери затронутые тесты для регрессии",
            WorkspaceJourney.J3_FAILURE_TRIAGE, "Разбери результаты прогона, падения тестов и подготовь ретест",
            WorkspaceJourney.J4_EXPLORATORY_UI, "Проведи исследовательскую UI проверку страницы оплаты",
            WorkspaceJourney.J5_SECURITY_REVIEW, "Проверь OpenAPI, RBAC и IDOR безопасность API",
            WorkspaceJourney.J6_TEST_DATA, "Подготовь синтетические тестовые данные и маскирование PII",
            WorkspaceJourney.J7_RELEASE_GATE, "Оцени готовность релиза и вынеси решение go/no-go"
        );

        examples.forEach((journey, message) -> {
            AgentTaskWorkspaceRoute route = factory.recommend(workspace(message), null, Map.of(), Instant.EPOCH);
            assertThat(route.definition().journey()).isEqualTo(journey);
            assertThat(route.definition().integrity()).isEqualTo(RouteDefinitionIntegrity.VERIFIED);
            assertThat(route.definition().definitionHash()).hasSize(64);
            assertThat(route.steps()).isNotEmpty();
            assertThat(route.completionGate())
                .containsEntry("executionAllowed", true)
                .containsEntry("executionState", "READY")
                .containsEntry("requiresCodexBrowserUiProof", journey == WorkspaceJourney.J4_EXPLORATORY_UI);
            List<String> requiredEvidence = ((List<?>) route.completionGate().get("requiredEvidenceIds"))
                .stream().map(String::valueOf).toList();
            List<String> producedEvidence = route.steps().stream()
                .flatMap(step -> step.expectedArtifacts().stream())
                .toList();
            assertThat(producedEvidence).containsAll(requiredEvidence);
        });
    }

    @Test
    void forbiddenCapabilityBlocksWholeRoute() {
        AgentTaskRuntimeProfileSnapshot readonly = new AgentTaskRuntimeProfileSnapshot(
            "CHAT_READONLY", "fp", "TEST", "Только чтение", List.of(), List.of("RUNTIME_ACTION"),
            Map.of(), Map.of(), Map.of(), Map.of("allowExternalIntegrations", false, "allowWriteScopes", false)
        );

        AgentTaskWorkspaceRoute route = factory.recommend(
            workspace("Подготовь синтетические тестовые данные и маскирование PII"), readonly, Map.of(), Instant.EPOCH
        );

        assertThat(route.status()).isEqualTo(AgentTaskWorkspaceRouteStatus.BLOCKED);
        assertThat(route.steps()).allSatisfy(step -> assertThat(step.status().name()).isEqualTo("BLOCKED"));
        assertThat(route.environment()).containsEntry("profileCompatible", false);
        assertThat(route.completionGate())
            .containsEntry("profileCompatible", false)
            .containsEntry("executionAllowed", false);
    }

    @Test
    void snapshotRoundTripKeepsDefinitionIdentityHashAndIntegrity() {
        AgentTaskWorkspaceRouteSnapshotMapper mapper = new AgentTaskWorkspaceRouteSnapshotMapper();
        AgentTaskWorkspaceRoute route = factory.recommend(
            workspace("Оцени готовность выпуска и вынеси решение go/no-go"), null, Map.of(), Instant.EPOCH
        );

        AgentTaskWorkspaceRoute restored = mapper.fromJson(mapper.toJson(route));

        assertThat(restored.definition()).isEqualTo(route.definition());
        validator.validateForExecution(
            restored.definition(), catalog.required(WorkspaceJourney.J7_RELEASE_GATE), hasher
        );
    }

    @Test
    void legacyAdapterSnapshotCannotPassExecutionValidation() {
        AgentTaskWorkspaceRoute route = factory.recommend(
            workspace("Подготовь стратегический план портфеля и рассчитай ROI"), null, Map.of(), Instant.EPOCH
        );

        assertThat(route.definition().integrity()).isEqualTo(RouteDefinitionIntegrity.LEGACY_UNVERIFIED);
        assertThat(route.completionGate()).containsEntry("executionAllowed", false);
        assertThatThrownBy(() -> validator.validateForExecution(
            route.definition(), catalog.required(WorkspaceJourney.J7_RELEASE_GATE), hasher
        )).isInstanceOf(WorkspaceRouteValidationException.class)
            .satisfies(error -> assertThat(((WorkspaceRouteValidationException) error).reasonCode())
                .isEqualTo("ROUTE_SNAPSHOT_UNVERIFIED"));
    }

    private AgentTaskWorkspace workspace(String title) {
        AgentTaskWorkspace workspace = new AgentTaskWorkspace();
        workspace.setId(UUID.randomUUID());
        workspace.setTaskTitle(title);
        workspace.setRepoRoot("C:/repo");
        workspace.setWorktreePath("C:/repo/.agent-worktrees/test");
        workspace.setBaseRef("HEAD");
        workspace.setBranchName("agent/test");
        return workspace;
    }
}
