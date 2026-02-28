package com.example.ragollama.testcases.application.service;

import com.example.ragollama.shared.exception.NotFoundException;
import com.example.ragollama.testcases.api.dto.ChecklistDraftResponse;
import com.example.ragollama.testcases.api.dto.ReviewDraftRequest;
import com.example.ragollama.testcases.api.dto.UpdateDraftRequest;
import com.example.ragollama.testcases.application.mapper.TestCaseMapper;
import com.example.ragollama.testcases.domain.entity.ChecklistDraft;
import com.example.ragollama.testcases.domain.entity.TestCaseReview;
import com.example.ragollama.testcases.domain.repository.ChecklistDraftRepository;
import com.example.ragollama.testcases.domain.repository.TestCaseReviewRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Сервис для управления черновиками чек-листов.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DraftService {

    private final ChecklistDraftRepository draftRepository;
    private final TestCaseReviewRepository reviewRepository;
    private final TestCaseMapper mapper;

    @Transactional
    public Mono<ChecklistDraftResponse> createDraft(ChecklistDraft draft) {
        if (draft.getCreatedAt() == null) draft.setCreatedAt(OffsetDateTime.now());
        if (draft.getUpdatedAt() == null) draft.setUpdatedAt(OffsetDateTime.now());

        return draftRepository.save(draft)
                .map(savedDraft -> {
                    log.info("Создан черновик чек-листа: {} (source={})", savedDraft.getId(), savedDraft.getSourceId());
                    return mapper.toChecklistDraftResponse(savedDraft);
                });
    }

    public Mono<ChecklistDraftResponse> getDraft(UUID id) {
        return draftRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Черновик не найден: " + id)))
                .map(mapper::toChecklistDraftResponse);
    }

    public Flux<ChecklistDraftResponse> getDraftsByProject(UUID projectId) {
        return draftRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                .map(mapper::toChecklistDraftResponse);
    }

    public Flux<ChecklistDraftResponse> getDraftsBySource(UUID sourceId) {
        return draftRepository.findAllBySourceIdOrderByCreatedAtDesc(sourceId)
                .map(mapper::toChecklistDraftResponse);
    }

    @Transactional
    public Mono<ChecklistDraftResponse> updateDraft(UUID id, UpdateDraftRequest request, String updatedBy) {
        return draftRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Черновик не найден: " + id)))
                .flatMap(draft -> {
                    mapper.updateDraftFromRequest(draft, request);
                    draft.setUpdatedAt(OffsetDateTime.now());
                    return draftRepository.save(draft);
                })
                .map(savedDraft -> {
                    log.info("Обновлен черновик: {} (by {})", id, updatedBy);
                    return mapper.toChecklistDraftResponse(savedDraft);
                });
    }

    @Transactional
    public Mono<ChecklistDraftResponse> reviewDraft(UUID id, ReviewDraftRequest request, String reviewer) {
        return draftRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Черновик не найден: " + id)))
                .flatMap(draft -> {
                    draft.setStatus(request.decision());
                    draft.setReviewedBy(reviewer);
                    draft.setReviewedAt(OffsetDateTime.now());
                    draft.setReviewComments(request.comments());
                    draft.setHumanReviewed(true);
                    draft.setUpdatedAt(OffsetDateTime.now());
                    return draftRepository.save(draft);
                })
                .flatMap(draft -> {
                    TestCaseReview review = TestCaseReview.builder()
                            .draftId(id)
                            .reviewer(reviewer)
                            .decision(TestCaseReview.ReviewDecision.valueOf(request.decision().name()))
                            .comments(request.comments())
                            .createdAt(OffsetDateTime.now())
                            .build();
                    return reviewRepository.save(review)
                            .thenReturn(draft);
                })
                .map(draft -> {
                    log.info("Черновик {} ревьюирован: {} (by {})", id, request.decision(), reviewer);
                    return mapper.toChecklistDraftResponse(draft);
                });
    }

    public Mono<ChecklistDraft> getDraftEntity(UUID id) {
        return draftRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Черновик не найден: " + id)));
    }
}