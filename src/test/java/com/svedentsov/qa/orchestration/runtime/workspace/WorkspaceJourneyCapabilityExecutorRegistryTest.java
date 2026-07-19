package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Executor;
import com.svedentsov.qa.orchestration.runtime.workspace.route.RequiredCapability;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceJourney;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCatalog;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.ApproveRequirementChangeSetUseCase;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.PrepareRequirementJourneyUseCase;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.PublishRequirementChangeSetUseCase;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementPublishPauseCoordinator;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementTmsPublisher;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.AffectedTestResolverPort;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.ImpactRegressionJourneyService;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionImpactAnalyzerPort;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionScmPort;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionCiGateway;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class WorkspaceJourneyCapabilityExecutorRegistryTest {

    @Test
    void everyJ1ToJ7CapabilityHasAnExplicitMissingDependencyCode() {
        assertThat(WorkspaceJourneyCapabilityDependencyCatalog.all().keySet())
                .containsExactlyInAnyOrderElementsOf(
                        WorkspaceRouteCapabilities.all().stream().map(RequiredCapability::id).toList());
        assertThat(WorkspaceJourneyCapabilityDependencyCatalog.all().values())
                .allMatch(code -> code.matches("J[1-7]_[A-Z0-9_]+_MISSING"));
    }

    @Test
    void missingTypedAdapterBlocksJourneyBeforeAWorkspaceRunIsCreated() {
        WorkspaceJourneyCapabilityExecutorRegistry registry =
                new WorkspaceJourneyCapabilityExecutorRegistry(List.of());

        StepVerifier.create(registry.requireExecutable(WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(WorkspaceJourneyCapabilityUnavailableException.class);
                    WorkspaceJourneyCapabilityUnavailableException unavailable =
                            (WorkspaceJourneyCapabilityUnavailableException) error;
                    assertThat(unavailable.capabilityId()).isEqualTo("qa.requirements.analyze");
                    assertThat(unavailable.failureCode())
                            .isEqualTo("J1_WORKSPACE_REQUIREMENT_CONTEXT_ADAPTER_MISSING");
                })
                .verify();
    }

    @Test
    void journeyIsExecutableOnlyWhenEveryFrozenCapabilityHasAnExplicitAdapter() {
        WorkspaceRouteCatalog catalog = new WorkspaceRouteCatalog();
        List<Executor> adapters = catalog
                .required(WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS)
                .steps().stream()
                .flatMap(step -> step.requiredCapabilities().stream())
                .map(FakeExecutor::new)
                .map(executor -> (Executor) executor)
                .toList();
        WorkspaceJourneyCapabilityExecutorRegistry registry =
                new WorkspaceJourneyCapabilityExecutorRegistry(catalog, adapters);

        StepVerifier.create(registry.requireExecutable(WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS))
                .verifyComplete();
    }

    @Test
    void duplicateAdapterBindingFailsAtCompositionTime() {
        RequiredCapability capability = WorkspaceRouteCapabilities.REQUIREMENT_ANALYSIS;
        assertThatThrownBy(() -> new WorkspaceJourneyCapabilityExecutorRegistry(
                List.of(new FakeExecutor(capability), new FakeExecutor(capability))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("WORKSPACE_JOURNEY_EXECUTOR_BINDING_DUPLICATE");
    }

    @Test
    void productionJ1AndJ2ExecutorsPassJ8PreflightWhileJ3ToJ7RemainFailClosed() {
        J1WorkspaceArtifactSupport support = mock(J1WorkspaceArtifactSupport.class);
        J2WorkspaceArtifactSupport j2Support = mock(J2WorkspaceArtifactSupport.class);
        PrepareRequirementJourneyUseCase prepare = mock(PrepareRequirementJourneyUseCase.class);
        RequirementPublishPauseCoordinator pauses = mock(RequirementPublishPauseCoordinator.class);
        ImpactRegressionJourneyService regression = mock(ImpactRegressionJourneyService.class);
        List<Executor> executors = List.of(
                new J1RequirementAnalysisExecutor(support),
                new J1RiskModelExecutor(support),
                new J1TestDraftExecutor(support),
                new J1TestReviewExecutor(
                        support, prepare, pauses,
                        mock(TestCaseRepository.class),
                        mock(TestCaseProjectRepository.class)),
                new J1TmsPublishExecutor(
                        support, prepare,
                        mock(ApproveRequirementChangeSetUseCase.class),
                        mock(PublishRequirementChangeSetUseCase.class), pauses),
                new J2DiffExecutor(j2Support, mock(RegressionScmPort.class)),
                new J2ImpactExecutor(j2Support,
                        mock(RegressionImpactAnalyzerPort.class),
                        mock(AffectedTestResolverPort.class)),
                new J2PlanExecutor(j2Support, regression),
                new J2CiExecutor(j2Support, regression, mock(RegressionCiGateway.class),
                        mock(J2RegressionCiApprovalBoundary.class)));
        WorkspaceJourneyCapabilityExecutorRegistry registry =
                new WorkspaceJourneyCapabilityExecutorRegistry(executors);

        StepVerifier.create(registry.requireExecutable(WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS))
                .verifyComplete();
        StepVerifier.create(registry.requireExecutable(WorkspaceJourney.J2_IMPACT_REGRESSION))
                .verifyComplete();
        for (WorkspaceJourney journey : WorkspaceJourney.values()) {
            if (journey == WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS
                    || journey == WorkspaceJourney.J2_IMPACT_REGRESSION) {
                continue;
            }
            StepVerifier.create(registry.requireExecutable(journey))
                    .expectError(WorkspaceJourneyCapabilityUnavailableException.class)
                    .verify();
        }
    }

    @Test
    void springRegistersExactlyFiveJ1ExecutorsOnlyWhenTheRealDependencySetExists() {
        ApplicationContextRunner complete = new ApplicationContextRunner()
                .withUserConfiguration(J1WorkspaceJourneyExecutorConfiguration.class)
                .withBean(ObjectMapper.class, () -> new ObjectMapper().findAndRegisterModules())
                .withBean(WorkspaceJourneyContextArtifactReader.class,
                        () -> mock(WorkspaceJourneyContextArtifactReader.class))
                .withBean(WorkspaceExecutionArtifactStore.class,
                        () -> mock(WorkspaceExecutionArtifactStore.class))
                .withBean(PrepareRequirementJourneyUseCase.class,
                        () -> mock(PrepareRequirementJourneyUseCase.class))
                .withBean(ApproveRequirementChangeSetUseCase.class,
                        () -> mock(ApproveRequirementChangeSetUseCase.class))
                .withBean(PublishRequirementChangeSetUseCase.class,
                        () -> mock(PublishRequirementChangeSetUseCase.class))
                .withBean(RequirementPublishPauseCoordinator.class,
                        () -> mock(RequirementPublishPauseCoordinator.class))
                .withBean(RequirementTmsPublisher.class,
                        () -> mock(RequirementTmsPublisher.class))
                .withBean(TestCaseRepository.class,
                        () -> mock(TestCaseRepository.class))
                .withBean(TestCaseProjectRepository.class,
                        () -> mock(TestCaseProjectRepository.class));

        complete.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBeansOfType(Executor.class)).hasSize(5);
        });

        new ApplicationContextRunner()
                .withUserConfiguration(J1WorkspaceJourneyExecutorConfiguration.class)
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .withBean(WorkspaceExecutionArtifactStore.class,
                        () -> mock(WorkspaceExecutionArtifactStore.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBeansOfType(Executor.class)).isEmpty();
                });
    }

    @Test
    void springRegistersExactlyFourJ2ExecutorsOnlyWhenTheRealDependencySetExists() {
        ApplicationContextRunner complete = new ApplicationContextRunner()
                .withUserConfiguration(J2WorkspaceJourneyExecutorConfiguration.class)
                .withBean(ObjectMapper.class, () -> new ObjectMapper().findAndRegisterModules())
                .withBean(WorkspaceJourneyContextArtifactReader.class,
                        () -> mock(WorkspaceJourneyContextArtifactReader.class))
                .withBean(WorkspaceExecutionArtifactStore.class,
                        () -> mock(WorkspaceExecutionArtifactStore.class))
                .withBean(RegressionScmPort.class, () -> mock(RegressionScmPort.class))
                .withBean(RegressionImpactAnalyzerPort.class,
                        () -> mock(RegressionImpactAnalyzerPort.class))
                .withBean(AffectedTestResolverPort.class,
                        () -> mock(AffectedTestResolverPort.class))
                .withBean(ImpactRegressionJourneyService.class,
                        () -> mock(ImpactRegressionJourneyService.class))
                .withBean(RegressionCiGateway.class,
                        () -> mock(RegressionCiGateway.class))
                .withBean(J2RegressionCiApprovalBoundary.class,
                        () -> mock(J2RegressionCiApprovalBoundary.class));

        complete.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBeansOfType(Executor.class)).hasSize(4);
        });

        new ApplicationContextRunner()
                .withUserConfiguration(J2WorkspaceJourneyExecutorConfiguration.class)
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .withBean(WorkspaceExecutionArtifactStore.class,
                        () -> mock(WorkspaceExecutionArtifactStore.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBeansOfType(Executor.class)).isEmpty();
                });
    }

    private static final class FakeExecutor implements Executor {
        private final Binding binding;

        private FakeExecutor(RequiredCapability capability) {
            this.binding = new Binding(
                    capability.id(), capability.version(), capability.type(),
                    "test." + capability.id());
        }

        @Override
        public Binding binding() {
            return binding;
        }

        @Override
        public Mono<Result> execute(Command command) {
            return Mono.error(new AssertionError("preflight must not execute adapters"));
        }
    }
}
