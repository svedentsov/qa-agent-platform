package com.svedentsov.qa.issues.application.service;

import com.svedentsov.qa.issues.api.dto.IssueCommentDto;
import com.svedentsov.qa.issues.application.mapper.IssueCommentMapper;
import com.svedentsov.qa.issues.domain.entity.IssueComment;
import com.svedentsov.qa.issues.domain.repository.IssueCommentRepository;
import com.svedentsov.qa.issues.domain.repository.IssueRepository;
import com.svedentsov.qa.shared.exception.NotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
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
    private final R2dbcEntityTemplate entityTemplate;

    public Flux<IssueCommentDto> getCommentsByIssue(UUID issueId) {
        return commentRepository.findAllByIssueIdOrderByCreatedAtDesc(issueId)
                .map(mapper::toCommentDto);
    }

    @Transactional
    public Mono<IssueCommentDto> addComment(UUID issueId, String content, String createdBy) {
        return Mono.fromCallable(() -> UUID.fromString(createdBy))
                .flatMap(authorId -> issueRepository.existsById(issueId)
                        .flatMap(exists -> {
                            if (!exists) {
                                return Mono.error(new NotFoundException("Задача не найдена: " + issueId));
                            }

                            IssueComment comment = IssueComment.builder()
                                    .id(UUID.randomUUID())
                                    .issueId(issueId)
                                    .content(content)
                                    .authorId(authorId)
                                    .authorType("HUMAN")
                                    .createdAt(OffsetDateTime.now())
                                    .updatedAt(OffsetDateTime.now())
                                    .build();

                            return entityTemplate.insert(IssueComment.class).using(comment);
                        }))
                .map(mapper::toCommentDto)
                .doOnSuccess(comment -> log.info("Добавлен комментарий к задаче {} от {}", issueId, createdBy));
    }

    @Transactional
    public Mono<IssueCommentDto> updateComment(UUID commentId, String content, String updatedBy) {
        return commentRepository.findById(commentId)
                .switchIfEmpty(Mono.error(new NotFoundException("Комментарий не найден: " + commentId)))
                .flatMap(comment -> {
                    comment.setContent(content);
                    comment.setUpdatedAt(OffsetDateTime.now());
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
