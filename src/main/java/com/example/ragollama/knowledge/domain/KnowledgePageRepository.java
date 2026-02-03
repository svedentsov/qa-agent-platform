package com.example.ragollama.knowledge.domain;

import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface KnowledgePageRepository extends ReactiveCrudRepository<KnowledgePage, UUID> {
    Flux<KnowledgePage> findAllByOrderByUpdatedAtDesc();

    @Modifying
    @Query("UPDATE knowledge_pages SET status = :status, error_message = :error WHERE id = :id")
    Mono<Void> updateStatus(UUID id, String status, String error);
}
