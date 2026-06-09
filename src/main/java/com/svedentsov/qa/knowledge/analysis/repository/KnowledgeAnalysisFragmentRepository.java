package com.svedentsov.qa.knowledge.analysis.repository;

import com.svedentsov.qa.knowledge.analysis.domain.KnowledgeAnalysisFragment;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface KnowledgeAnalysisFragmentRepository extends ReactiveCrudRepository<KnowledgeAnalysisFragment, UUID> {

    Flux<KnowledgeAnalysisFragment> findByRunIdOrderBySourceOrderAscTitleAsc(UUID runId);

    Mono<Void> deleteByRunId(UUID runId);

    @Query("""
            SELECT COUNT(*)
            FROM knowledge_analysis_fragments
            WHERE run_id = :runId
              AND COALESCE(test_model_source, FALSE) = TRUE
            """)
    Mono<Long> countTestModelSources(@Param("runId") UUID runId);
}
