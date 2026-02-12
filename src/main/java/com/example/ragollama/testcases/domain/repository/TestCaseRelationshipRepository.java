package com.example.ragollama.testcases.domain.repository;

import com.example.ragollama.testcases.domain.entity.TestCaseRelationship;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface TestCaseRelationshipRepository extends R2dbcRepository<TestCaseRelationship, UUID> {

    Flux<TestCaseRelationship> findAllBySourceTestCaseIdOrderByCreatedAtDesc(UUID sourceTestCaseId);

    Flux<TestCaseRelationship> findAllByTargetTestCaseIdOrderByCreatedAtDesc(UUID targetTestCaseId);

    Flux<TestCaseRelationship> findAllByRelationshipTypeOrderByCreatedAtDesc(TestCaseRelationship.RelationshipType relationshipType);
}
