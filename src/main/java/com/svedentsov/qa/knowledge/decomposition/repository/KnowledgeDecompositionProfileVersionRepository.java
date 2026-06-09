package com.svedentsov.qa.knowledge.decomposition.repository;

import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionProfileVersion;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface KnowledgeDecompositionProfileVersionRepository extends ReactiveCrudRepository<KnowledgeDecompositionProfileVersion, UUID> {

    @Query("""
            SELECT * FROM knowledge_decomposition_profile_versions
            WHERE profile_id = :profileId
            ORDER BY version DESC
            """)
    Flux<KnowledgeDecompositionProfileVersion> findByProfileIdOrderByVersionDesc(@Param("profileId") UUID profileId);

    @Query("""
            SELECT COALESCE(MAX(version), 0)
            FROM knowledge_decomposition_profile_versions
            WHERE profile_id = :profileId
            """)
    Mono<Integer> findMaxVersion(@Param("profileId") UUID profileId);

    @Modifying
    @Query("""
            UPDATE knowledge_decomposition_profile_versions
            SET status = CASE WHEN id = :versionId THEN 'ACTIVE' ELSE 'ARCHIVED' END
            WHERE profile_id = :profileId
            """)
    Mono<Integer> markPublished(@Param("profileId") UUID profileId, @Param("versionId") UUID versionId);
}
