package com.svedentsov.qa.agent.pipelines.core.service;

import com.svedentsov.qa.agent.pipelines.core.domain.CustomPipeline;
import com.svedentsov.qa.agent.pipelines.core.repository.CustomPipelineRepository;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CustomPipelineServiceTest {

    @Test
    void createIgnoresClientControlledCreatorAndUsesAuthenticatedActor() {
        CustomPipelineRepository repository = mock(CustomPipelineRepository.class);
        SecurityContextAccessor securityContextAccessor = mock(SecurityContextAccessor.class);
        CustomPipelineService service = new CustomPipelineService(
                repository,
                mock(AgentRegistryService.class),
                securityContextAccessor
        );
        String principalId = UUID.randomUUID().toString();
        when(securityContextAccessor.resolveActor("spoofed-user")).thenReturn(Mono.just(principalId));
        when(repository.existsByName("secure-pipeline")).thenReturn(Mono.just(false));
        when(repository.save(any(CustomPipeline.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        CustomPipeline pipeline = CustomPipeline.builder()
                .name("secure-pipeline")
                .createdBy("spoofed-user")
                .stages(List.of(CustomPipeline.PipelineStageConfig.builder()
                        .order(1)
                        .agents(List.of(CustomPipeline.AgentConfig.builder()
                                .agentName("test-designer")
                                .required(true)
                                .build()))
                        .build()))
                .build();

        StepVerifier.create(service.createPipeline(pipeline))
                .assertNext(saved -> {
                    org.assertj.core.api.Assertions.assertThat(saved.getCreatedBy()).isEqualTo(principalId);
                    org.assertj.core.api.Assertions.assertThat(saved.getId()).isNotNull();
                })
                .verifyComplete();

        verify(securityContextAccessor).resolveActor("spoofed-user");
    }
}
