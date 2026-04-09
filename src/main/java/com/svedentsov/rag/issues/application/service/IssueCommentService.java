package com.svedentsov.rag.issues.application.service;

import com.svedentsov.rag.issues.api.dto.IssueCommentDto;
import com.svedentsov.rag.issues.application.mapper.IssueCommentMapper;
import com.svedentsov.rag.issues.domain.entity.IssueComment;
import com.svedentsov.rag.issues.domain.repository.IssueCommentRepository;
import com.svedentsov.rag.issues.domain.repository.IssueRepository;
import com.svedentsov.rag.shared.exception.NotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Сервис для управления комментариями к задачам.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IssueCommentService {

    private final IssueCommentRepository commentRepository;
    private final IssueRepository issueRepository;
    private final IssueCommentMapper mapper;

    public Flux<IssueCommentDto> getCommentsByIssue(UUID issueId) {
        return commentRepository.findAllByIssueIdOrderByCreatedAtDesc(issueId)
                .map(mapper::toCommentDto);
    }

    @Transactional
    public Mono<IssueCommentDto> addComment(UUID issueId, String content, String createdBy) {
        return issueRepository.existsById(issueId)
                .flatMap(exists -> {
                    if (!exists) {
                        return Mono.error(new NotFoundException("Задача не найдена: " + issueId));
                    }

                    IssueComment comment = IssueComment.builder()
                            .issueId(issueId)
                            .content(content)
                            .authorId(null) // authorId is UUID, controller passes String
                            .createdAt(OffsetDateTime.now())
                            .build();

                    return commentRepository.save(comment);
                })
                .map(mapper::toCommentDto)
                .doOnSuccess(comment -> log.info("Добавлен комментарий к задаче {} от {}", issueId, createdBy));
    }

    @Transactional
    public Mono<IssueCommentDto> updateComment(UUID commentId, String content, String updatedBy) {
        return commentRepository.findById(commentId)
                .switchIfEmpty(Mono.error(new NotFoundException("Комментарий не найден: " + commentId)))
                .flatMap(comment -> {
                    comment.setContent(content);
                    // IssueComment entity doesn't have updatedBy and updatedAt fields
                    return commentRepository.save(comment);
                })
                .map(mapper::toCommentDto);
    }

    @Transactional
    public Mono<Void> deleteComment(UUID commentId) {
        return commentRepository.deleteById(commentId)
                .doOnSuccess(v -> log.info("Комментарий удален: {}", commentId));
    }
}
