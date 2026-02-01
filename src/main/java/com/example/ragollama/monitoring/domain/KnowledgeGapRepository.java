package com.example.ragollama.monitoring.domain;

import com.example.ragollama.monitoring.model.KnowledgeGap;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface KnowledgeGapRepository extends ReactiveCrudRepository<KnowledgeGap, UUID> {
    @Modifying
    @Query("DELETE FROM knowledge_gaps WHERE query_text = :queryText")
    Mono<Void> deleteByQueryText(String queryText);
}
