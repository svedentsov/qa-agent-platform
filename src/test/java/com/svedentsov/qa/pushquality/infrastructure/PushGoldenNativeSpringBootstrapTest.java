package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.dataset.application.*;
import com.svedentsov.qa.pushquality.dataset.infrastructure.*;
import com.svedentsov.qa.pushquality.evaluatorquality.application.*;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.*;
import com.svedentsov.qa.pushquality.evaluatorquality.api.PushGoldenPipelineRunController;
import com.svedentsov.qa.pushquality.worker.PushGoldenPipelineWorker;
import io.r2dbc.spi.ConnectionFactory;
import io.r2dbc.spi.ConnectionFactoryMetadata;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.dao.annotation.PersistenceExceptionTranslationPostProcessor;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import reactor.core.publisher.Mono;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Real Spring construction/proxies for the entire native path, without database or model side effects. */
class PushGoldenNativeSpringBootstrapTest {
    @EnableScheduling
    static class Scheduling { }
    @Test void constructsTheNativeControllerWorkerAndAllRuntimeRepositories() {
        var connections=new AtomicInteger();
        ConnectionFactory factory=new ConnectionFactory() {
            public Mono<io.r2dbc.spi.Connection> create() {
                connections.incrementAndGet(); return Mono.error(new AssertionError("Unexpected bootstrap database call"));
            }
            public ConnectionFactoryMetadata getMetadata() { return () -> "PostgreSQL"; }
        };
        try (var context=createContext(factory,"http://127.0.0.1:1",false)) {
            verifyContext(context);
            assertThat(connections.get()).isZero();
        }
    }

    static AnnotationConfigApplicationContext createContext(ConnectionFactory factory,String providerUrl,boolean scheduled) {
        var context=new AnnotationConfigApplicationContext();
        try {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("native-bootstrap",
                Map.of("spring.ai.ollama.base-url",providerUrl,
                    "app.pushquality.golden-inference.base-url",providerUrl,
                    "app.pushquality.golden-inference.provider","LOCAL_AI",
                    "app.pushquality.golden-pipeline-worker.initial-delay",scheduled ? "PT0.1S":"PT1H",
                    "app.pushquality.golden-pipeline-worker.poll-delay",scheduled ? "PT1S":"PT1H")));
            context.registerBean(PersistenceExceptionTranslationPostProcessor.class,() -> {
                var processor=new PersistenceExceptionTranslationPostProcessor(); processor.setProxyTargetClass(true); return processor;
            });
            context.registerBean(DatabaseClient.class,() -> DatabaseClient.create(factory));
            context.registerBean(R2dbcTransactionManager.class,() -> new R2dbcTransactionManager(factory));
            context.registerBean(ObjectMapper.class,() -> new ObjectMapper().findAndRegisterModules());
            context.registerBean(WebClient.Builder.class,WebClient::builder);
            context.registerBean(PushProjectScopeAuthorizer.class,() -> mock(PushProjectScopeAuthorizer.class));
            context.registerBean(PermissionDecisionService.class,() -> mock(PermissionDecisionService.class));
            context.registerBean(java.time.Clock.class,java.time.Clock::systemUTC);
            context.registerBean(PushDatasetTestRunService.class,()->new PushDatasetTestRunService(context.getBean(PushProjectScopeAuthorizer.class),
                context.getBean(PermissionDecisionService.class),context.getBean(PushDatasetPort.class),context.getBean(PushDatasetTestRunPort.class),
                mock(PushEvaluatorProfilePublicationPort.class),mock(PushGlobalEvaluatorPort.class),mock(PushEvaluatorPromptLineageCompiler.class),
                mock(com.svedentsov.qa.pushquality.application.run.PushEvaluationUploadService.class),
                mock(com.svedentsov.qa.pushquality.application.run.PushEvaluationStartService.class),
                context.getBean(PostgresPushQualityDatasetArtifactStore.class),
                java.time.Clock.systemUTC(),context.getBean(ObjectMapper.class),mock(PushEvaluatorControlDependencyCapture.class)));
            context.register(Scheduling.class,PushGoldenWorkerIdentity.class,PushGoldenNativeAdmissionService.class,PushGoldenNativeWorkerProcessor.class,
                PushGoldenNativeStageWorkflow.class,
                PushGoldenNativeWaveBootstrap.class,PushGoldenNativeReadinessService.class,PushGoldenPipelineWorker.class,
                PushGoldenNativeMaterializationService.class,PushGoldenDatasetReleaseService.class,
                PushGoldenNativeControlService.class,PushGoldenNativeControlPlanner.class,PushGoldenDatasetCorpusService.class,
                PostgresPushGoldenNativePublicationRepository.class,
                PushGoldenControlIsolationService.class,PostgresPushGoldenNativeControlRepository.class,
                PostgresPushGoldenControlIsolationRepository.class,PostgresPushGoldenIsolationEvidenceRepository.class,
                PostgresPushDatasetRepository.class,PostgresPushDatasetTestRunRepository.class,ApacheCommonsPushCsvParser.class,
                PostgresPushGoldenDatasetRepository.class,PostgresPushGoldenDatasetReleaseRepository.class,
                PushGoldenPipelineRunService.class,PushGoldenPipelineRunController.class,PushGoldenReviewWaveCoordinator.class,
                PushGoldenInferenceReadService.class,PostgresPushGoldenRecordedCallRepository.class,
                com.svedentsov.qa.pushquality.dataset.api.PushGoldenPublicationController.class,
                com.svedentsov.qa.pushquality.dataset.application.PushGoldenPublicationReadService.class,
                com.svedentsov.qa.pushquality.dataset.infrastructure.PostgresPushGoldenPublicationReadRepository.class,
                com.svedentsov.qa.pushquality.evaluatorquality.api.PushGoldenInferenceController.class,
                PushGoldenReviewPacketPlanner.class,PushGoldenReviewPacketExecutor.class,PushGoldenReviewPacketProtocol.class,
                PushGoldenInferenceService.class,PushGoldenInferenceProtocol.class,HttpPushGoldenInferenceTransport.class,
                PushGoldenDatasetAnnotationService.class,PushEvaluatorLlmSettingsResolver.class,PushProjectDictionaryCodec.class,
                PostgresPushGoldenNativeAdmissionRepository.class,PostgresPushGoldenNativeWorkerRepository.class,
                PostgresPushGoldenPipelineStageStateRepository.class,PostgresPushGoldenPipelineStageEvidenceRepository.class,
                PostgresPushGoldenPipelineRunRepository.class,PostgresPushGoldenInferenceSettingsRepository.class,
                PostgresPushGoldenReviewWaveRepository.class,PostgresPushGoldenReviewPacketRepository.class,
                PostgresPushGoldenReviewPlanningRepository.class,PostgresPushGoldenInferenceRepository.class,
                PostgresPushGoldenDatasetAnnotationRepository.class,PostgresPushGoldenAiAuthorityRepository.class,
                PostgresPushEvaluatorLlmSettingsRepository.class,PostgresPushProjectDictionaryRepository.class,
                PostgresPushQualityDatasetArtifactStore.class);
            context.refresh();
            return context;
        } catch (RuntimeException | Error failure) {
            context.close();
            throw failure;
        }
    }

    private static void verifyContext(AnnotationConfigApplicationContext context) {
            assertThat(context.getBean(PushGoldenPipelineRunController.class)).isNotNull();
            assertThat(context.getBean(com.svedentsov.qa.pushquality.dataset.api.PushGoldenPublicationController.class)).isNotNull();
            assertThat(AopUtils.isCglibProxy(context.getBean(
                com.svedentsov.qa.pushquality.dataset.infrastructure.PostgresPushGoldenPublicationReadRepository.class))).isTrue();
            assertThat(context.getBean(PushGoldenPipelineWorker.class)).isNotNull();
            assertThat(context.getBean(ScheduledAnnotationBeanPostProcessor.class).getScheduledTasks()).hasSize(1);
            for (var repository:List.of(PostgresPushGoldenNativeAdmissionRepository.class,PostgresPushGoldenNativeWorkerRepository.class,
                PostgresPushGoldenPipelineStageStateRepository.class,PostgresPushGoldenPipelineStageEvidenceRepository.class,
                PostgresPushGoldenInferenceSettingsRepository.class,PostgresPushGoldenReviewWaveRepository.class,
                PostgresPushGoldenReviewPacketRepository.class,PostgresPushGoldenReviewPlanningRepository.class,PostgresPushGoldenNativeControlRepository.class))
                assertThat(AopUtils.isCglibProxy(context.getBean(repository))).as(repository.getSimpleName()).isTrue();
            context.getBean(PushGoldenInferenceTransport.class).requireSettings(new PushGoldenInferencePort.Settings(
                "LOCAL_AI","technical-bootstrap-model",32768,8192,BigDecimal.ZERO,600));
    }
}
