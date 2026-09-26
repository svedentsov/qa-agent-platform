package com.svedentsov.qa.pushquality.configuration;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.projects.application.ProjectAccessPolicy;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfileDefaultService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfileDefaultPort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort;
import com.svedentsov.qa.pushquality.application.PushProfileCatalogService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityAuditReceiptBoundary;
import com.svedentsov.qa.pushquality.application.port.audit.PushAuditReceiptPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushActorPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushExecutionIdentityPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushProjectAccessPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushProjectView;
import com.svedentsov.qa.pushquality.application.port.scoring.PushSoftScoringPort;
import com.svedentsov.qa.pushquality.infrastructure.PushSemanticProviderConfiguration;
import com.svedentsov.qa.pushquality.integration.platform.PushQualityPlatformAdaptersConfiguration;
import com.svedentsov.qa.pushquality.integration.platform.audit.PlatformPushAuditReceiptAdapter;
import com.svedentsov.qa.pushquality.integration.platform.identity.PlatformPushActorAdapter;
import com.svedentsov.qa.pushquality.integration.platform.identity.PlatformPushExecutionIdentityAdapter;
import com.svedentsov.qa.pushquality.integration.platform.identity.PlatformPushPermissionAdapter;
import com.svedentsov.qa.pushquality.integration.platform.identity.PlatformPushProjectAccessAdapter;
import com.svedentsov.qa.pushquality.integration.platform.scoring.PushSoftScoringAdapter;
import com.svedentsov.qa.pushquality.worker.PushAgentOpsPublicationWorker;
import com.svedentsov.qa.pushquality.worker.PushDatasetExportWorker;
import com.svedentsov.qa.pushquality.worker.PushDatasetTestRunWorker;
import com.svedentsov.qa.pushquality.worker.PushEvaluationWorker;
import com.svedentsov.qa.pushquality.worker.PushEvaluationWorkerSchedulingConfiguration;
import com.svedentsov.qa.pushquality.worker.PushEvaluatorTestRunWorker;
import com.svedentsov.qa.pushquality.worker.PushExportWorker;
import com.svedentsov.qa.pushquality.worker.PushProjectOperationalObservationCleanupWorker;
import com.svedentsov.qa.pushquality.worker.PushRetentionWorker;
import com.svedentsov.qa.pushquality.worker.PushRowEvaluationWorker;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceiptWriter;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.WebFilter;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class PushQualityModuleCompositionTest {

    private static final String PROVIDER_BASE_URL =
        "http://127.0.0.1:11434";

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
        .withInitializer(context -> context.addBeanFactoryPostProcessor(
            PushQualityModuleCompositionTest::makeApplicationBeansLazy
        ))
        .withUserConfiguration(
            PushQualityModuleConfiguration.class,
            PushQualityPlatformAdaptersConfiguration.class,
            TestSchedulingConfiguration.class,
            CompleteHostAdaptersConfiguration.class,
            BoundaryRequirementConfiguration.class
        )
        .withPropertyValues(
            "spring.ai.ollama.base-url=" + PROVIDER_BASE_URL,
            "app.pushquality.worker.enabled=true",
            "app.pushquality.export-worker.enabled=true",
            "app.pushquality.retention-worker.enabled=true",
            "app.pushquality.dataset-export-worker.enabled=true",
            "app.pushquality.dataset-test-run-worker.enabled=true",
            "app.pushquality.evaluator-test-run-worker.enabled=true",
            "app.pushquality.agentops-publication-worker.enabled=true",
            "app.pushquality.operational-observations.cleanup-enabled=true"
        );

    @Test
    void moduleScanDoesNotDiscoverHostAdapters() {
        baseRunner()
            .withUserConfiguration(PushQualityModuleConfiguration.class)
            .run(context -> {
                assertThat(context).hasNotFailed();
                assertThat(context.getBeanNamesForType(
                    PushActorPort.class, true, false
                )).isEmpty();
                assertThat(context.getBeanNamesForType(
                    PushProjectAccessPort.class, true, false
                )).isEmpty();
                assertThat(context.getBeanNamesForType(
                    PushPermissionPort.class, true, false
                )).isEmpty();
                assertThat(context.getBeanNamesForType(
                    PushExecutionIdentityPort.class, true, false
                )).isEmpty();
                assertThat(context.getBeanNamesForType(
                    PushAuditReceiptPort.class, true, false
                )).isEmpty();
                assertThat(context.getBeanNamesForType(
                    PushSoftScoringPort.class, true, false
                )).isEmpty();
            });
    }

    @Test
    void createsOneAdapterProviderAndSchedulingOwnerWithoutCallingProvider()
        throws Exception {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertSingleBeanType(context, PushActorPort.class);
            assertSingleBeanType(context, PushProjectAccessPort.class);
            assertSingleBeanType(context, PushPermissionPort.class);
            assertSingleBeanType(context, PushExecutionIdentityPort.class);
            assertSingleBeanType(context, PushAuditReceiptPort.class);
            assertThat(context.getBeanNamesForType(
                PushSoftScoringPort.class, true, false
            )).hasSize(1);
            assertThat(context.getBean(PushSoftScoringPort.class))
                .isInstanceOf(PushSoftScoringAdapter.class);

            assertThat(context.getBeanNamesForType(
                PushQualityModuleConfiguration.class, true, false
            )).hasSize(1);
            assertThat(context.getBeanNamesForType(
                PushQualityPlatformAdaptersConfiguration.class, true, false
            )).hasSize(1);
            assertThat(context.getBeanNamesForType(
                PushSemanticProviderConfiguration.class, true, false
            )).hasSize(1);
            assertThat(context.getBeanNamesForType(
                WebClient.class, true, false
            )).containsExactly("pushSemanticProviderWebClient");
            assertThat(context.getBeanNamesForType(
                PushEvaluationWorkerSchedulingConfiguration.class,
                true,
                false
            )).hasSize(1);
            assertSingleBeanName(context, PushEvaluationWorker.class,
                "pushEvaluationWorker");
            assertSingleBeanName(context, PushRowEvaluationWorker.class,
                "pushRowEvaluationWorker");
            assertSingleBeanName(context, PushExportWorker.class,
                "pushExportWorker");
            assertSingleBeanName(context, PushRetentionWorker.class,
                "pushRetentionWorker");
            assertSingleBeanName(context, PushDatasetExportWorker.class,
                "pushDatasetExportWorker");
            assertSingleBeanName(context, PushDatasetTestRunWorker.class,
                "pushDatasetTestRunWorker");
            assertSingleBeanName(context, PushEvaluatorTestRunWorker.class,
                "pushEvaluatorTestRunWorker");
            assertSingleBeanName(context, PushAgentOpsPublicationWorker.class,
                "pushAgentOpsPublicationWorker");
            assertSingleBeanName(
                context,
                PushProjectOperationalObservationCleanupWorker.class,
                "pushProjectOperationalObservationCleanupWorker"
            );
            assertThat(context.getBeanNamesForType(
                ScheduledAnnotationBeanPostProcessor.class, true, false
            )).hasSize(1);
            assertThat(context.getBean(PushActorPort.class))
                .isInstanceOf(PlatformPushActorAdapter.class);
            assertThat(context.getBean(PushProjectAccessPort.class))
                .isInstanceOf(PlatformPushProjectAccessAdapter.class);
            assertThat(context.getBean(PushPermissionPort.class))
                .isInstanceOf(PlatformPushPermissionAdapter.class);
            assertThat(context.getBean(PushExecutionIdentityPort.class))
                .isInstanceOf(PlatformPushExecutionIdentityAdapter.class);
            assertThat(context.getBean(PushAuditReceiptPort.class))
                .isInstanceOf(PlatformPushAuditReceiptAdapter.class);
            assertThat(context.getBeanNamesForType(
                WebFilter.class, true, false
            )).contains("pushQualityFailureApiMapper");

            context.getBean(PushQualityAuditReceiptBoundary.class);
            verifyNoInteractions(context.getBean(AuditRuntimeSourceReceiptWriter.class));
            verifyNoInteractions(context.getBean(WebClient.Builder.class));
        });
    }

    @Test
    void refusesToCreateReceiptBoundaryWithoutPlatformReceiptWriter() {
        runnerWithoutReceiptWriter().run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(
                org.springframework.beans.factory.NoSuchBeanDefinitionException.class
            );
        });
    }

    @Test
    void refusesToCreateReceiptBoundaryWithoutReactiveTransactionManager() {
        runnerWithoutTransactionManager().run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(
                org.springframework.beans.factory.NoSuchBeanDefinitionException.class
            );
        });
    }

    @Test
    void coreCommandAndQueryBindingsResolveWithInMemoryPorts() {
        new ApplicationContextRunner()
            .withUserConfiguration(
                CoreUseCaseSliceConfiguration.class,
                InMemoryCorePortsConfiguration.class
            )
            .run(context -> {
                assertThat(context).hasNotFailed();
                assertThat(context.getBean(
                    PushEvaluatorProfileDefaultService.class
                )).isNotNull();
                assertThat(context.getBean(
                    PushProfileCatalogService.class
                )).isNotNull();
                assertThat(context.getBeanNamesForType(
                    PushProjectAccessPort.class, true, false
                )).containsExactly("inMemoryPushProjectAccessPort");
                assertThat(context.getBeanNamesForType(
                    PushPermissionPort.class, true, false
                )).containsExactly("inMemoryPushPermissionPort");
                assertThat(context.getBeanNamesForType(
                    PushEvaluatorProfilePublicationPort.class, true, false
                )).containsExactly(
                    "inMemoryPushEvaluatorProfilePublicationPort"
                );
                assertThat(context.getBeanNamesForType(
                    PushEvaluatorProfileDefaultPort.class, true, false
                )).containsExactly(
                    "inMemoryPushEvaluatorProfileDefaultPort"
                );
            });
    }

    @Test
    void coreContextFailsWhenRequiredProjectAccessAdapterIsMissing() {
        new ApplicationContextRunner()
            .withUserConfiguration(
                CoreUseCaseSliceConfiguration.class,
                InMemoryCorePortsWithoutProjectAccessConfiguration.class
            )
            .run(context -> {
                assertThat(context).hasFailed();
                assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(
                    org.springframework.beans.factory.NoSuchBeanDefinitionException.class
                );
            });
    }

    private ApplicationContextRunner runnerWithoutReceiptWriter() {
        return baseRunner().withUserConfiguration(
            PushQualityModuleConfiguration.class,
            PushQualityPlatformAdaptersConfiguration.class,
            TestSchedulingConfiguration.class,
            HostIdentityAndPermissionConfiguration.class,
            TransactionManagerConfiguration.class,
            BoundaryRequirementConfiguration.class
        );
    }

    private ApplicationContextRunner runnerWithoutTransactionManager() {
        return baseRunner().withUserConfiguration(
            PushQualityModuleConfiguration.class,
            PushQualityPlatformAdaptersConfiguration.class,
            TestSchedulingConfiguration.class,
            HostIdentityAndPermissionConfiguration.class,
            ReceiptWriterConfiguration.class,
            BoundaryRequirementConfiguration.class
        );
    }

    private ApplicationContextRunner baseRunner() {
        return new ApplicationContextRunner()
            .withInitializer(context -> context.addBeanFactoryPostProcessor(
                PushQualityModuleCompositionTest::makeApplicationBeansLazy
            ))
            .withPropertyValues(
                "spring.ai.ollama.base-url=" + PROVIDER_BASE_URL
            );
    }

    private static <T> void assertSingleBeanName(
        org.springframework.context.ApplicationContext context,
        Class<T> type,
        String expectedName
    ) {
        assertThat(context.getBeanNamesForType(type, true, false))
            .containsExactly(expectedName);
    }

    private static <T> void assertSingleBeanType(
        org.springframework.context.ApplicationContext context,
        Class<T> type
    ) {
        assertThat(context.getBeanNamesForType(type, true, false))
            .hasSize(1);
    }

    private static void makeApplicationBeansLazy(
        ConfigurableListableBeanFactory beanFactory
    ) {
        for (String name : beanFactory.getBeanDefinitionNames()) {
            beanFactory.getBeanDefinition(name).setLazyInit(true);
        }
        if (beanFactory.containsBeanDefinition("pushQualityBoundaryEagerProbe")) {
            beanFactory.getBeanDefinition("pushQualityBoundaryEagerProbe")
                .setLazyInit(false);
        }
    }

    // Test fixtures are explicitly passed to ApplicationContextRunner. Keep
    // them free of component stereotypes so module scanning cannot discover them.
    @EnableScheduling
    static class TestSchedulingConfiguration {
    }

    static class BoundaryRequirementConfiguration {

        @Bean
        SmartInitializingSingleton pushQualityBoundaryEagerProbe(
            PushQualityAuditReceiptBoundary boundary
        ) {
            return () -> {
                // Resolving the mandatory boundary at startup is the contract.
            };
        }
    }

    static class CompleteHostAdaptersConfiguration {

        @Bean
        SecurityContextAccessor securityContextAccessor() {
            return mock(SecurityContextAccessor.class);
        }

        @Bean
        ProjectAccessPolicy projectAccessPolicy() {
            return mock(ProjectAccessPolicy.class);
        }

        @Bean
        PermissionDecisionService permissionDecisionService() {
            return mock(PermissionDecisionService.class);
        }

        @Bean
        AuditRuntimeSourceReceiptWriter auditRuntimeSourceReceiptWriter() {
            return mock(AuditRuntimeSourceReceiptWriter.class);
        }

        @Bean
        ReactiveTransactionManager reactiveTransactionManager() {
            return mock(ReactiveTransactionManager.class);
        }

        @Bean
        WebClient.Builder webClientBuilder() {
            return mock(WebClient.Builder.class);
        }

        @Bean
        ScoringEngine scoringEngine() {
            return mock(ScoringEngine.class);
        }
    }

    static class HostIdentityAndPermissionConfiguration {

        @Bean
        SecurityContextAccessor securityContextAccessor() {
            return mock(SecurityContextAccessor.class);
        }

        @Bean
        ProjectAccessPolicy projectAccessPolicy() {
            return mock(ProjectAccessPolicy.class);
        }

        @Bean
        PermissionDecisionService permissionDecisionService() {
            return mock(PermissionDecisionService.class);
        }

        @Bean
        WebClient.Builder webClientBuilder() {
            return mock(WebClient.Builder.class);
        }
    }

    static class ReceiptWriterConfiguration {

        @Bean
        AuditRuntimeSourceReceiptWriter auditRuntimeSourceReceiptWriter() {
            return mock(AuditRuntimeSourceReceiptWriter.class);
        }
    }

    static class TransactionManagerConfiguration {

        @Bean
        ReactiveTransactionManager reactiveTransactionManager() {
            return mock(ReactiveTransactionManager.class);
        }
    }

    @Import({
        PushProjectScopeAuthorizer.class,
        PushEvaluatorProfileDefaultService.class,
        PushProfileCatalogService.class
    })
    static class CoreUseCaseSliceConfiguration {
    }

    @Import(CoreNonProjectPortsConfiguration.class)
    static class InMemoryCorePortsConfiguration {

        @Bean
        PushProjectAccessPort inMemoryPushProjectAccessPort() {
            return new InMemoryPushProjectAccessPort();
        }
    }

    @Import(CoreNonProjectPortsConfiguration.class)
    static class InMemoryCorePortsWithoutProjectAccessConfiguration {
    }

    static class CoreNonProjectPortsConfiguration {

        @Bean
        PushPermissionPort inMemoryPushPermissionPort() {
            return new InMemoryPushPermissionPort();
        }

        @Bean
        PushEvaluatorProfilePublicationPort
        inMemoryPushEvaluatorProfilePublicationPort() {
            return new InMemoryPushEvaluatorProfilePublicationPort();
        }

        @Bean
        PushEvaluatorProfileDefaultPort
        inMemoryPushEvaluatorProfileDefaultPort() {
            return new InMemoryPushEvaluatorProfileDefaultPort();
        }

        @Bean
        Clock coreSliceClock() {
            return Clock.systemUTC();
        }
    }

    private static final class InMemoryPushProjectAccessPort
        implements PushProjectAccessPort {

        @Override
        public Mono<PushActor> requireProjectAccess(UUID projectId) {
            return Mono.empty();
        }

        @Override
        public Flux<PushProjectView> accessibleActiveProjects() {
            return Flux.empty();
        }
    }

    private static final class InMemoryPushPermissionPort
        implements PushPermissionPort {

        @Override
        public Mono<Boolean> can(String permission) {
            return Mono.just(true);
        }

        @Override
        public Mono<Void> require(String permission) {
            return Mono.empty();
        }

        @Override
        public Mono<Void> requireAdminControlPlane(String permission) {
            return Mono.empty();
        }
    }

    private static final class InMemoryPushEvaluatorProfilePublicationPort
        implements PushEvaluatorProfilePublicationPort {

        @Override
        public Mono<StoredPublication> append(
            com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication publication,
            String actorId
        ) {
            return Mono.empty();
        }

        @Override
        public Mono<StoredPublication> find(
            UUID projectId,
            UUID profileId,
            long profileVersion
        ) {
            return Mono.empty();
        }

        @Override
        public Mono<StoredPublication> findPublished(
            UUID projectId,
            UUID profileId,
            long profileVersion
        ) {
            return Mono.empty();
        }

        @Override
        public Mono<StoredPublication> findById(
            UUID projectId,
            UUID publicationId
        ) {
            return Mono.empty();
        }
    }

    private static final class InMemoryPushEvaluatorProfileDefaultPort
        implements PushEvaluatorProfileDefaultPort {

        @Override
        public Mono<DefaultEvent> append(
            UUID projectId,
            UUID publicationId,
            String selectedBy,
            java.time.Instant selectedAt
        ) {
            return Mono.empty();
        }

        @Override
        public Mono<DefaultEvent> appendIfChanged(
            UUID projectId,
            UUID publicationId,
            String selectedBy,
            java.time.Instant selectedAt
        ) {
            return Mono.empty();
        }

        @Override
        public Mono<DefaultEvent> findLatest(UUID projectId) {
            return Mono.empty();
        }
    }
}
