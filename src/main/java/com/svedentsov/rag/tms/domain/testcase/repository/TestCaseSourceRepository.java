package com.svedentsov.rag.tms.domain.testcase.repository;

import com.svedentsov.rag.tms.domain.testcase.entity.TestCaseSource;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface TestCaseSourceRepository extends R2dbcRepository<TestCaseSource, UUID> {

    Flux<TestCaseSource> findAllByProjectIdOrderByCreatedAtDesc(UUID projectId);

    Flux<TestCaseSource> findAllByProjectIdAndSourceTypeOrderByCreatedAtDesc(UUID projectId, TestCaseSource.SourceType sourceType);

    Flux<TestCaseSource> findAllByContentHash(String contentHash);
}