package com.svedentsov.qa.knowledge.artifact.service;

import com.svedentsov.qa.knowledge.artifact.dto.ArtifactAgentFeatureFlagDto;
import com.svedentsov.qa.knowledge.artifact.dto.UpdateArtifactAgentFeatureFlagRequest;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactAgentFeatureFlagRepository;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class ArtifactAgentRolloutService {

    private final ArtifactAgentFeatureFlagRepository flagRepository;
    private final ArtifactJsonMapper jsonMapper;
    private final ArtifactDtoMapper dtoMapper;

    public Flux<ArtifactAgentFeatureFlagDto> listFeatureFlags() {
        return flagRepository.findAllByOrderByKeyAsc()
                .map(dtoMapper::toDto);
    }

    public Mono<ArtifactAgentFeatureFlagDto> updateFeatureFlag(
            String key,
            UpdateArtifactAgentFeatureFlagRequest request) {

        return flagRepository.findById(key)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Feature flag артефактного агента не найден: " + key)))
                .flatMap(flag -> {
                    if (request.enabled() != null) {
                        flag.setEnabled(request.enabled());
                    }
                    if (request.metadata() != null) {
                        flag.setMetadataJson(jsonMapper.toJson(request.metadata()));
                    } else if (flag.getMetadataJson() == null) {
                        flag.setMetadataJson(jsonMapper.toJson(Map.of()));
                    }
                    return flagRepository.save(flag);
                })
                .map(dtoMapper::toDto);
    }
}
