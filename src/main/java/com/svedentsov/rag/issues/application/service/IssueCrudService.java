package com.svedentsov.rag.issues.application.service;

import com.svedentsov.rag.issues.api.dto.CreateIssueRequest;
import com.svedentsov.rag.issues.api.dto.IssueResponse;
import com.svedentsov.rag.issues.api.dto.UpdateIssueRequest;
import com.svedentsov.rag.issues.application.mapper.IssueMapper;
import com.svedentsov.rag.issues.domain.entity.Issue;
import com.svedentsov.rag.issues.domain.model.IssueStatus;
import com.svedentsov.rag.issues.domain.repository.IssueRepository;
import com.svedentsov.rag.shared.exception.NotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Сервис для CRUD операций с задачами.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IssueCrudService {

    private final IssueRepository IssueRepository;
    private final IssueMapper mapper;

    @Transactional
    public Mono<IssueResponse> createIssue(CreateIssueRequest request, String createdBy) {
        return Mono.defer(() -> {
                    Issue Issue = mapper.toIssueEntity(request, createdBy);
                    return IssueRepository.save(Issue);
                })
                .map(Issue -> {
                    log.info("Создана задача: {} (id={})", Issue.getTitle(), Issue.getId());
                    return mapper.toIssueResponse(Issue);
                });
    }

    public Mono<IssueResponse> getIssue(UUID id) {
        return IssueRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Задача не найдена: " + id)))
                .map(mapper::toIssueResponse);
    }

    public Mono<Issue> getIssueEntity(UUID id) {
        return IssueRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Задача не найдена: " + id)));
    }

    public Flux<IssueResponse> getIssuesByProject(UUID projectId) {
        return IssueRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                .filter(t -> t.getStatus() != IssueStatus.ARCHIVED)
                .map(mapper::toIssueResponse);
    }

    public Flux<IssueResponse> getIssuesByAssignee(UUID assigneeId) {
        return IssueRepository.findAllByAssigneeIdOrderByPriorityAscCreatedAtDesc(assigneeId)
                .map(mapper::toIssueResponse);
    }

    public Flux<IssueResponse> getIssuesByStatus(IssueStatus status) {
        return IssueRepository.findAllByStatusOrderByPriorityAscCreatedAtDesc(status)
                .map(mapper::toIssueResponse);
    }

    @Transactional
    public Mono<IssueResponse> updateIssue(UUID id, UpdateIssueRequest request, String updatedBy) {
        return IssueRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Задача не найдена: " + id)))
                .flatMap(Issue -> {
                    // Применяем изменения
                    mapper.updateIssueFromRequest(Issue, request);
                    Issue.updateBy(updatedBy);
                    return IssueRepository.save(Issue);
                })
                .map(Issue -> {
                    log.info("Обновлена задача: {} (by {})", id, updatedBy);
                    return mapper.toIssueResponse(Issue);
                });
    }

    @Transactional
    public Mono<IssueResponse> changeStatus(UUID id, IssueStatus newStatus, String changedBy) {
        return IssueRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Задача не найдена: " + id)))
                .flatMap(Issue -> {
                    final IssueStatus oldStatus = Issue.getStatus();
                    if (oldStatus == newStatus) {
                        return Mono.just(Issue);
                    }

                    Issue.setStatus(newStatus);
                    Issue.updateBy(changedBy);
                    return IssueRepository.save(Issue)
                            .doOnNext(saved -> log.info("Изменен статус задачи {}: {} → {}", id, oldStatus, newStatus));
                })
                .map(Issue -> mapper.toIssueResponse(Issue));
    }

    @Transactional
    public Mono<Void> changeStatus(UUID id, String targetStatus, String changedBy) {
        IssueStatus newStatus = IssueStatus.valueOf(targetStatus);
        return changeStatus(id, newStatus, changedBy).then();
    }

    @Transactional
    public Mono<Void> deleteIssue(UUID id, String deletedBy) {
        return IssueRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Задача не найдена: " + id)))
                .flatMap(Issue -> {
                    Issue.setStatus(IssueStatus.ARCHIVED);
                    Issue.updateBy(deletedBy);
                    return IssueRepository.save(Issue);
                })
                .doOnSuccess(Issue -> log.info("Задача архивирована: {} (by {})", id, deletedBy))
                .then();
    }
}
