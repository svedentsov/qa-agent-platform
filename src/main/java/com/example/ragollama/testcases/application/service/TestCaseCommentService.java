package com.example.ragollama.testcases.application.service;

import com.example.ragollama.shared.exception.NotFoundException;
import com.example.ragollama.testcases.domain.entity.TestCaseComment;
import com.example.ragollama.testcases.domain.repository.TestCaseCommentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Сервис для управления комментариями к тест-кейсам.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TestCaseCommentService {

    private final TestCaseCommentRepository commentRepository;

    // ==================== Comment Operations ====================

    @Transactional
    public Mono<TestCaseComment> createComment(TestCaseComment comment) {
        if (comment.getCreatedAt() == null) {
            comment.setCreatedAt(OffsetDateTime.now());
        }
        if (comment.getUpdatedAt() == null) {
            comment.setUpdatedAt(OffsetDateTime.now());
        }

        return commentRepository.save(comment)
                .doOnSuccess(c -> log.info("Создан комментарий {} для тест-кейса {}", 
                        c.getId(), c.getTestCaseId()));
    }

    public Mono<TestCaseComment> getComment(UUID id) {
        return commentRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Комментарий не найден: " + id)));
    }

    public Flux<TestCaseComment> getCommentsByTestCase(UUID testCaseId) {
        return commentRepository.findActiveByTestCaseId(testCaseId);
    }

    public Flux<TestCaseComment> getRootComments(UUID testCaseId) {
        return commentRepository.findAllByTestCaseIdAndParentCommentIdIsNullOrderByCreatedAtAsc(testCaseId);
    }

    public Flux<TestCaseComment> getReplies(UUID parentCommentId) {
        return commentRepository.findAllByParentCommentIdOrderByCreatedAtAsc(parentCommentId);
    }

    @Transactional
    public Mono<TestCaseComment> updateComment(UUID id, String content, String updatedBy) {
        return commentRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Комментарий не найден: " + id)))
                .flatMap(comment -> {
                    if (comment.getIsDeleted()) {
                        return Mono.error(new IllegalStateException("Нельзя редактировать удалённый комментарий"));
                    }
                    comment.setContent(content);
                    comment.setUpdatedBy(updatedBy);
                    comment.setUpdatedAt(OffsetDateTime.now());
                    comment.setIsEdited(true);
                    return commentRepository.save(comment);
                })
                .doOnSuccess(c -> log.info("Обновлён комментарий {}", id));
    }

    @Transactional
    public Mono<Void> deleteComment(UUID id, String deletedBy) {
        return commentRepository.softDelete(id, deletedBy)
                .then()
                .doOnSuccess(v -> log.info("Удалён комментарий {}", id));
    }

    // ==================== Resolution ====================

    @Transactional
    public Mono<TestCaseComment> resolveComment(UUID id, String resolvedBy) {
        return commentRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Комментарий не найден: " + id)))
                .flatMap(comment -> {
                    if (comment.getCommentType() != TestCaseComment.CommentType.QUESTION) {
                        return Mono.error(new IllegalStateException(
                                "Можно разрешить только комментарий типа QUESTION"));
                    }
                    return commentRepository.resolve(id, resolvedBy)
                            .then(Mono.just(comment));
                })
                .flatMap(comment -> commentRepository.findById(id))
                .doOnSuccess(c -> log.info("Разрешён комментарий {} (by {})", id, resolvedBy));
    }

    public Flux<TestCaseComment> getOpenQuestions(UUID testCaseId) {
        return commentRepository.findOpenQuestionsByTestCaseId(testCaseId);
    }

    // ==================== Mentions ====================

    public Flux<TestCaseComment> getCommentsWithMention(String username) {
        return commentRepository.findByMention(username);
    }

    // ==================== Reactions ====================

    @Transactional
    public Mono<TestCaseComment> addReaction(UUID commentId, String reaction, String username) {
        return commentRepository.findById(commentId)
                .switchIfEmpty(Mono.error(new NotFoundException("Комментарий не найден: " + commentId)))
                .flatMap(comment -> {
                    // Реакции хранятся как JSON: {"👍": ["user1", "user2"], "❤️": ["user3"]}
                    // Для простоты используем мапу
                    java.util.Map<String, java.util.List<String>> reactions = 
                            comment.getReactions() != null 
                                    ? new java.util.HashMap<>(parseReactions(comment.getReactions().asString()))
                                    : new java.util.HashMap<>();
                    
                    reactions.computeIfAbsent(reaction, k -> new java.util.ArrayList<>())
                            .add(username);
                    
                    // Убираем дубликаты
                    reactions.put(reaction, reactions.get(reaction).stream()
                            .distinct()
                            .collect(java.util.stream.Collectors.toList()));
                    
                    try {
                        comment.setReactions(io.r2dbc.postgresql.codec.Json.of(
                                new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(reactions)));
                    } catch (Exception e) {
                        log.error("Error serializing reactions", e);
                    }
                    comment.setUpdatedAt(OffsetDateTime.now());
                    
                    return commentRepository.save(comment);
                })
                .doOnSuccess(c -> log.debug("Добавлена реакция {} к комментарию {}", reaction, commentId));
    }

    @Transactional
    public Mono<TestCaseComment> removeReaction(UUID commentId, String reaction, String username) {
        return commentRepository.findById(commentId)
                .switchIfEmpty(Mono.error(new NotFoundException("Комментарий не найден: " + commentId)))
                .flatMap(comment -> {
                    java.util.Map<String, java.util.List<String>> reactions = 
                            parseReactions(comment.getReactions().asString());
                    
                    if (reactions.containsKey(reaction)) {
                        reactions.get(reaction).remove(username);
                        if (reactions.get(reaction).isEmpty()) {
                            reactions.remove(reaction);
                        }
                    }
                    
                    try {
                        comment.setReactions(io.r2dbc.postgresql.codec.Json.of(
                                new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(reactions)));
                    } catch (Exception e) {
                        log.error("Error serializing reactions", e);
                    }
                    comment.setUpdatedAt(OffsetDateTime.now());
                    
                    return commentRepository.save(comment);
                });
    }

    @SuppressWarnings("unchecked")
    private java.util.Map<String, java.util.List<String>> parseReactions(String json) {
        try {
            if (json == null || json.isBlank()) {
                return new java.util.HashMap<>();
            }
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            return mapper.readValue(json, java.util.Map.class);
        } catch (Exception e) {
            log.error("Error parsing reactions", e);
            return new java.util.HashMap<>();
        }
    }

    // ==================== Statistics ====================

    public Mono<Long> getCommentCount(UUID testCaseId) {
        return commentRepository.countByTestCaseId(testCaseId);
    }

    public Mono<Long> getOpenQuestionsCount(UUID testCaseId) {
        return commentRepository.countByTestCaseIdAndIsResolvedFalse(testCaseId);
    }

    public Flux<TestCaseComment> getRecentComments(UUID projectId, int limit) {
        return commentRepository.findRecentByProjectId(projectId, limit);
    }
}