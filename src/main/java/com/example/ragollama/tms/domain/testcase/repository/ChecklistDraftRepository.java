package com.example.ragollama.tms.domain.testcase.repository;

import com.example.ragollama.tms.domain.testcase.entity.ChecklistDraft;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface ChecklistDraftRepository extends R2dbcRepository<ChecklistDraft, UUID> {

    Flux<ChecklistDraft> findAllByProjectIdOrderByCreatedAtDesc(UUID projectId);

    Flux<ChecklistDraft> findAllBySourceIdOrderByCreatedAtDesc(UUID sourceId);

    Flux<ChecklistDraft> findAllByStatusOrderByCreatedAtDesc(ChecklistDraft.DraftStatus status);

    Flux<ChecklistDraft> findAllByProjectIdAndStatusOrderByCreatedAtDesc(UUID projectId, ChecklistDraft.DraftStatus status);

    Mono<ChecklistDraft> findFirstBySourceIdOrderByCreatedAtDesc(UUID sourceId);

    Mono<Long> countByProjectIdAndStatus(UUID projectId, ChecklistDraft.DraftStatus status);
}
