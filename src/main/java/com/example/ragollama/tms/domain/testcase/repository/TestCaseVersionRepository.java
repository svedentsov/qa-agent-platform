package com.example.ragollama.tms.domain.testcase.repository;

import com.example.ragollama.tms.domain.testcase.entity.TestCaseVersion;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface TestCaseVersionRepository extends R2dbcRepository<TestCaseVersion, UUID> {

    Flux<TestCaseVersion> findAllByTestCaseIdOrderByVersionNumberDesc(UUID testCaseId);

    Mono<TestCaseVersion> findByTestCaseIdAndVersionNumber(UUID testCaseId, Integer versionNumber);

    Mono<TestCaseVersion> findFirstByTestCaseIdOrderByVersionNumberDesc(UUID testCaseId);

    Mono<TestCaseVersion> findFirstByTestCaseIdOrderByVersionNumberAsc(UUID testCaseId);

    Mono<Long> countByTestCaseId(UUID testCaseId);

    @Query("SELECT COALESCE(MAX(version_number), 0) FROM test_case_versions WHERE test_case_id = :testCaseId")
    Mono<Integer> findMaxVersionNumber(@Param("testCaseId") UUID testCaseId);

    @Query("""
            SELECT * FROM test_case_versions 
            WHERE test_case_id = :testCaseId 
            ORDER BY version_number DESC 
            LIMIT :limit OFFSET :offset
            """)
    Flux<TestCaseVersion> findPagedByTestCaseId(
            @Param("testCaseId") UUID testCaseId,
            @Param("limit") int limit,
            @Param("offset") int offset);

    @Query("""
            SELECT tcv.* FROM test_case_versions tcv
            WHERE tcv.changed_by = :changedBy
            ORDER BY tcv.changed_at DESC
            LIMIT :limit
            """)
    Flux<TestCaseVersion> findByChangedBy(
            @Param("changedBy") String changedBy,
            @Param("limit") int limit);

    @Query("""
            SELECT tcv.* FROM test_case_versions tcv
            WHERE tcv.test_case_id = :testCaseId
            AND tcv.change_type = :changeType
            ORDER BY tcv.version_number DESC
            """)
    Flux<TestCaseVersion> findByTestCaseIdAndChangeType(
            @Param("testCaseId") UUID testCaseId,
            @Param("changeType") TestCaseVersion.ChangeType changeType);

    @Query("""
            SELECT tcv.* FROM test_case_versions tcv
            WHERE tcv.test_case_id = :testCaseId
            AND tcv.version_number < :versionNumber
            ORDER BY tcv.version_number DESC
            LIMIT 1
            """)
    Mono<TestCaseVersion> findPreviousVersion(
            @Param("testCaseId") UUID testCaseId,
            @Param("versionNumber") Integer versionNumber);

    @Query("""
            SELECT tcv.* FROM test_case_versions tcv
            WHERE tcv.test_case_id = :testCaseId
            AND tcv.version_number > :versionNumber
            ORDER BY tcv.version_number ASC
            LIMIT 1
            """)
    Mono<TestCaseVersion> findNextVersion(
            @Param("testCaseId") UUID testCaseId,
            @Param("versionNumber") Integer versionNumber);
}