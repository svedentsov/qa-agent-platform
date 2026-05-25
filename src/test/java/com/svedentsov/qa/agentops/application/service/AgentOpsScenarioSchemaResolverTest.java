package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.SupportQualityRunRequest;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceArtifact;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceArtifactRepository;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentOpsScenarioSchemaResolverTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AgentOpsJsonService jsonService = new AgentOpsJsonService(objectMapper);
    private final AgentOpsEvidenceArtifactRepository artifactRepository = mock(AgentOpsEvidenceArtifactRepository.class);
    private final AgentOpsScenarioSchemaResolver resolver = new AgentOpsScenarioSchemaResolver(
            artifactRepository,
            jsonService,
            objectMapper
    );

    @Test
    void shouldResolveSchemaFromEvidenceArtifactMetadata() {
        UUID artifactId = UUID.randomUUID();
        Map<String, Object> schema = Map.of(
                "type", "object",
                "required", java.util.List.of("status")
        );
        AgentOpsEvidenceArtifact artifact = AgentOpsEvidenceArtifact.builder()
                .id(artifactId)
                .name("contract_schema_v1")
                .metadata(jsonService.toJson(Map.of("jsonSchema", schema)))
                .build();
        when(artifactRepository.findById(artifactId)).thenReturn(Mono.just(artifact));

        SupportQualityRunRequest request = SupportQualityRunRequest.builder()
                .expectedJsonSchemaArtifactId(artifactId)
                .build();

        StepVerifier.create(resolver.resolve(request))
                .assertNext(resolution -> {
                    assertTrue(resolution.schemaResolved());
                    assertEquals("contract_schema_v1", resolution.schemaName());
                    assertEquals("object", resolution.schema().get("type"));
                })
                .verifyComplete();
    }

    @Test
    void shouldReturnWarningWhenArtifactIsMissing() {
        UUID artifactId = UUID.randomUUID();
        when(artifactRepository.findById(artifactId)).thenReturn(Mono.empty());

        SupportQualityRunRequest request = SupportQualityRunRequest.builder()
                .expectedJsonSchemaArtifactId(artifactId)
                .build();

        StepVerifier.create(resolver.resolve(request))
                .assertNext(resolution -> {
                    assertTrue(resolution.enabled());
                    assertEquals(false, resolution.schemaResolved());
                    assertTrue(resolution.warning().contains("не найден"));
                })
                .verifyComplete();
    }
}
