package com.example.ragollama.tms.domain.testcase.repository;

import com.example.ragollama.tms.domain.testcase.entity.TestCaseRelationship;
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
