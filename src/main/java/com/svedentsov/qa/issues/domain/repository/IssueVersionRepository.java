package com.svedentsov.qa.issues.domain.repository;

import com.svedentsov.qa.issues.domain.entity.IssueVersion;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface IssueVersionRepository extends ReactiveCrudRepository<IssueVersion, UUID> {

    Flux<IssueVersion> findAllByIssueIdOrderByVersionDesc(UUID issueId);
}
