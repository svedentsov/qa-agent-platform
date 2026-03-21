package com.example.ragollama.tms.domain.integration.repository;

import com.example.ragollama.tms.domain.integration.entity.CollaborationTimeline;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface CollaborationTimelineRepository extends R2dbcRepository<CollaborationTimeline, UUID> {

    Flux<CollaborationTimeline> findAllByTestCaseIdOrderByCreatedAtDesc(UUID testCaseId);

    Flux<CollaborationTimeline> findAllByProjectIdOrderByCreatedAtDesc(UUID projectId);

    Flux<CollaborationTimeline> findAllByAgentNameOrderByCreatedAtDesc(String agentName);

    Flux<CollaborationTimeline> findAllByEventTypeOrderByCreatedAtDesc(String eventType);

    Flux<CollaborationTimeline> findTop10ByProjectIdOrderByCreatedAtDesc(UUID projectId);

    Mono<Long> countByTestCaseId(UUID testCaseId);
}