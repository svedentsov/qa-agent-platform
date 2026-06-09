package com.svedentsov.qa.knowledge.decomposition.repository;

import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionProfile;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface KnowledgeDecompositionProfileRepository extends ReactiveCrudRepository<KnowledgeDecompositionProfile, UUID> {

    @Query("""
            SELECT * FROM knowledge_decomposition_profiles
            ORDER BY
                CASE status
                    WHEN 'ACTIVE' THEN 0
                    WHEN 'DRAFT' THEN 1
                    ELSE 2
                END,
                updated_at DESC,
                name ASC
            """)
    Flux<KnowledgeDecompositionProfile> findAllOrdered();

    @Modifying
    @Query("""
            UPDATE knowledge_decomposition_profiles
            SET published_version_id = :versionId,
                status = 'ACTIVE',
                updated_at = NOW()
            WHERE id = :profileId
            """)
    Mono<Integer> publishVersion(@Param("profileId") UUID profileId, @Param("versionId") UUID versionId);
}
