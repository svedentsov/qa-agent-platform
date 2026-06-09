package com.svedentsov.qa.knowledge.artifact.repository;

import com.svedentsov.qa.knowledge.artifact.domain.ArtifactAgentFeatureFlag;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

@Repository
public interface ArtifactAgentFeatureFlagRepository extends ReactiveCrudRepository<ArtifactAgentFeatureFlag, String> {

    Flux<ArtifactAgentFeatureFlag> findAllByOrderByKeyAsc();
}
