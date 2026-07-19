package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAbExperimentRunRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioGenerationRequest;
import com.svedentsov.qa.agentops.domain.ab.entity.AgentOpsAbExperiment;
import com.svedentsov.qa.agentops.domain.ab.repository.AgentOpsAbExperimentMetricSnapshotRepository;
import com.svedentsov.qa.agentops.domain.ab.repository.AgentOpsAbExperimentRepository;
import com.svedentsov.qa.agentops.domain.ab.repository.AgentOpsAbExperimentRunRepository;
import com.svedentsov.qa.agentops.domain.ab.repository.AgentOpsAbExperimentRunStepRepository;
import com.svedentsov.qa.agentops.domain.ab.repository.AgentOpsAbExperimentVariantRepository;
import com.svedentsov.qa.agentops.domain.scenariogenerator.repository.AgentOpsGeneratedScenarioRepository;
import com.svedentsov.qa.agentops.domain.scenariogenerator.repository.AgentOpsScenarioGenerationRunRepository;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsPackageScenarioRepository;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.StaleBackgroundAuthorizationException;
import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import com.svedentsov.qa.shared.tokenization.TokenizationService;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentOpsBackgroundAuthorizationTest {

    @Test
    void abExperimentDoesNotPersistOrDetachWorkWhenAuthorizationSnapshotIsDenied() {
        AgentOpsAbExperimentRepository experimentRepository = mock(AgentOpsAbExperimentRepository.class);
        AgentOpsAbExperimentRunRepository runRepository = mock(AgentOpsAbExperimentRunRepository.class);
        BackgroundTaskSupervisor supervisor = mock(BackgroundTaskSupervisor.class);
        AgentOpsActorResolver actorResolver = mock(AgentOpsActorResolver.class);
        BackgroundAuthorizationService authorizationService = mock(BackgroundAuthorizationService.class);
        AgentOpsAbExperimentCommandService service = new AgentOpsAbExperimentCommandService(
                experimentRepository,
                mock(AgentOpsAbExperimentVariantRepository.class),
                mock(AgentOpsAbExperimentMetricSnapshotRepository.class),
                runRepository,
                mock(AgentOpsAbExperimentRunStepRepository.class),
                mock(SupportQualityService.class),
                mock(AgentOpsScorecardRepository.class),
                mock(AgentOpsJsonService.class),
                mock(TokenizationService.class),
                supervisor,
                actorResolver,
                authorizationService
        );
        UUID experimentId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        AgentOpsAbExperiment experiment = AgentOpsAbExperiment.builder()
                .id(experimentId)
                .status("DRAFT")
                .build();
        when(actorResolver.resolve(any())).thenReturn(Mono.just(actorId.toString()));
        when(experimentRepository.findById(experimentId)).thenReturn(Mono.just(experiment));
        when(runRepository.findLatestByExperimentId(experimentId)).thenReturn(Mono.empty());
        when(authorizationService.captureLease(eq(IamPermissionCatalog.AGENTOPS_MODEL_EDIT), any()))
                .thenReturn(Mono.error(new StaleBackgroundAuthorizationException()));

        StepVerifier.create(service.launchRun(
                        experimentId,
                        AgentOpsAbExperimentRunRequest.builder().requestedBy("spoofed").build()))
                .expectError(StaleBackgroundAuthorizationException.class)
                .verify();

        verify(authorizationService).captureLease(
                eq(IamPermissionCatalog.AGENTOPS_MODEL_EDIT),
                argThat(scope -> scope.kind() == AuthorizationResourceScope.Kind.INSTANCE
                        && scope.identifier().equals("agentops-ab-experiment:" + experimentId)));
        verify(runRepository, never()).save(any());
        verifyNoInteractions(supervisor);
    }

    @Test
    void scenarioGeneratorDoesNotPersistOrDetachWorkWhenAuthorizationSnapshotIsDenied() {
        AgentRegistryService registryService = mock(AgentRegistryService.class);
        AgentOpsScenarioGenerationRunRepository runRepository = mock(AgentOpsScenarioGenerationRunRepository.class);
        AgentOpsJsonService jsonService = mock(AgentOpsJsonService.class);
        AgentOpsActorResolver actorResolver = mock(AgentOpsActorResolver.class);
        BackgroundTaskSupervisor supervisor = mock(BackgroundTaskSupervisor.class);
        BackgroundAuthorizationService authorizationService = mock(BackgroundAuthorizationService.class);
        AgentOpsScenarioGeneratorService service = new AgentOpsScenarioGeneratorService(
                registryService,
                runRepository,
                mock(AgentOpsGeneratedScenarioRepository.class),
                mock(AgentOpsPackageScenarioRepository.class),
                mock(AgentOpsScenarioSimilarityService.class),
                mock(AgentOpsScenarioCardMetricsService.class),
                mock(AgentOpsScenarioGenerationPromptService.class),
                mock(AgentOpsScenarioQualityGateService.class),
                jsonService,
                actorResolver,
                supervisor,
                authorizationService
        );
        UUID actorId = UUID.randomUUID();
        when(registryService.getAllAgents()).thenReturn(List.of());
        when(jsonService.toJson(any())).thenReturn(Json.of("[]"));
        when(actorResolver.resolve(any())).thenReturn(Mono.just(actorId.toString()));
        when(authorizationService.captureLease(eq(IamPermissionCatalog.AGENTOPS_MODEL_EDIT), any()))
                .thenReturn(Mono.error(new StaleBackgroundAuthorizationException()));

        StepVerifier.create(service.generate(ScenarioGenerationRequest.builder()
                        .agentId("test-case-generator")
                        .goal("Сгенерировать негативные сценарии авторизации")
                        .dryRun(false)
                        .build()))
                .expectError(StaleBackgroundAuthorizationException.class)
                .verify();

        verify(authorizationService).captureLease(
                eq(IamPermissionCatalog.AGENTOPS_MODEL_EDIT),
                argThat(scope -> scope.kind() == AuthorizationResourceScope.Kind.INSTANCE
                        && scope.identifier().startsWith("agentops-scenario-generation:")));
        verify(runRepository, never()).save(any());
        verifyNoInteractions(supervisor);
    }
}
