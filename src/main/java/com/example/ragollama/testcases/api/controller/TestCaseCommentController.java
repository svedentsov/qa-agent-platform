package com.example.ragollama.testcases.api.controller;

import com.example.ragollama.testcases.api.dto.TestCaseCommentDto;
import com.example.ragollama.testcases.api.dto.TestCaseCommentMapper;
import com.example.ragollama.testcases.domain.entity.TestCaseComment;
import com.example.ragollama.testcases.application.service.TestCaseCommentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * REST контроллер для управления комментариями к тест-кейсам.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms")
@RequiredArgsConstructor
@Tag(name = "Test Case Comments", description = "API для управления комментариями")
public class TestCaseCommentController {

    private final TestCaseCommentService commentService;

    // ==================== Comment CRUD ====================

    @PostMapping("/test-cases/{testCaseId}/comments")
    @Operation(summary = "Создать комментарий к тест-кейсу")
    public Mono<ResponseEntity<TestCaseCommentDto>> createComment(
            @PathVariable UUID testCaseId,
            @Valid @RequestBody CreateCommentRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        
        TestCaseComment comment = TestCaseComment.builder()
                .testCaseId(testCaseId)
                .parentCommentId(request.parentCommentId())
                .content(request.content())
                .commentType(request.type() != null ? request.type() : TestCaseComment.CommentType.COMMENT)
                .mentions(request.mentions())
                .createdBy(userName)
                .build();

        return commentService.createComment(comment)
                .map(created -> ResponseEntity.status(HttpStatus.CREATED).body(TestCaseCommentMapper.toDto(created)));
    }

    @GetMapping("/comments/{id}")
    @Operation(summary = "Получить комментарий по ID")
    public Mono<ResponseEntity<TestCaseCommentDto>> getComment(@PathVariable UUID id) {
        return commentService.getComment(id)
                .map(comment -> ResponseEntity.ok(TestCaseCommentMapper.toDto(comment)));
    }

    @GetMapping("/test-cases/{testCaseId}/comments")
    @Operation(summary = "Получить все комментарии тест-кейса")
    public Flux<TestCaseCommentDto> getCommentsByTestCase(@PathVariable UUID testCaseId) {
        return commentService.getCommentsByTestCase(testCaseId)
                .map(TestCaseCommentMapper::toDto);
    }

    @GetMapping("/test-cases/{testCaseId}/comments/root")
    @Operation(summary = "Получить корневые комментарии (без ответов)")
    public Flux<TestCaseCommentDto> getRootComments(@PathVariable UUID testCaseId) {
        return commentService.getRootComments(testCaseId)
                .map(TestCaseCommentMapper::toDto);
    }

    @GetMapping("/comments/{parentCommentId}/replies")
    @Operation(summary = "Получить ответы на комментарий")
    public Flux<TestCaseCommentDto> getReplies(@PathVariable UUID parentCommentId) {
        return commentService.getReplies(parentCommentId)
                .map(TestCaseCommentMapper::toDto);
    }

    @PutMapping("/comments/{id}")
    @Operation(summary = "Обновить комментарий")
    public Mono<ResponseEntity<TestCaseCommentDto>> updateComment(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateCommentRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return commentService.updateComment(id, request.content(), userName)
                .map(comment -> ResponseEntity.ok(TestCaseCommentMapper.toDto(comment)));
    }

    @DeleteMapping("/comments/{id}")
    @Operation(summary = "Удалить комментарий")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> deleteComment(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return commentService.deleteComment(id, userName);
    }

    // ==================== Resolution ====================

    @PostMapping("/comments/{id}/resolve")
    @Operation(summary = "Разрешить вопрос")
    public Mono<ResponseEntity<TestCaseCommentDto>> resolveComment(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return commentService.resolveComment(id, userName)
                .map(comment -> ResponseEntity.ok(TestCaseCommentMapper.toDto(comment)));
    }

    @GetMapping("/test-cases/{testCaseId}/questions/open")
    @Operation(summary = "Получить открытые вопросы")
    public Flux<TestCaseCommentDto> getOpenQuestions(@PathVariable UUID testCaseId) {
        return commentService.getOpenQuestions(testCaseId)
                .map(TestCaseCommentMapper::toDto);
    }

    // ==================== Mentions ====================

    @GetMapping("/comments/mentions/{username}")
    @Operation(summary = "Получить комментарии с упоминанием пользователя")
    public Flux<TestCaseCommentDto> getCommentsWithMention(@PathVariable String username) {
        return commentService.getCommentsWithMention(username)
                .map(TestCaseCommentMapper::toDto);
    }

    // ==================== Reactions ====================

    @PostMapping("/comments/{commentId}/reactions")
    @Operation(summary = "Добавить реакцию на комментарий")
    public Mono<ResponseEntity<TestCaseCommentDto>> addReaction(
            @PathVariable UUID commentId,
            @RequestBody AddReactionRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return commentService.addReaction(commentId, request.reaction(), userName)
                .map(comment -> ResponseEntity.ok(TestCaseCommentMapper.toDto(comment)));
    }

    @DeleteMapping("/comments/{commentId}/reactions")
    @Operation(summary = "Удалить реакцию с комментария")
    public Mono<ResponseEntity<TestCaseCommentDto>> removeReaction(
            @PathVariable UUID commentId,
            @RequestParam String reaction,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return commentService.removeReaction(commentId, reaction, userName)
                .map(comment -> ResponseEntity.ok(TestCaseCommentMapper.toDto(comment)));
    }

    // ==================== Statistics ====================

    @GetMapping("/test-cases/{testCaseId}/comments/count")
    @Operation(summary = "Получить количество комментариев")
    public Mono<ResponseEntity<Long>> getCommentCount(@PathVariable UUID testCaseId) {
        return commentService.getCommentCount(testCaseId)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/test-cases/{testCaseId}/questions/count")
    @Operation(summary = "Получить количество открытых вопросов")
    public Mono<ResponseEntity<Long>> getOpenQuestionsCount(@PathVariable UUID testCaseId) {
        return commentService.getOpenQuestionsCount(testCaseId)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/projects/{projectId}/comments/recent")
    @Operation(summary = "Получить недавние комментарии проекта")
    public Flux<TestCaseCommentDto> getRecentComments(
            @PathVariable UUID projectId,
            @RequestParam(defaultValue = "20") int limit) {
        return commentService.getRecentComments(projectId, limit)
                .map(TestCaseCommentMapper::toDto);
    }

    // ==================== DTO Records ====================

    public record CreateCommentRequest(
        UUID parentCommentId,
        String content,
        TestCaseComment.CommentType type,
        String[] mentions
    ) {}

    public record UpdateCommentRequest(String content) {}

    public record AddReactionRequest(String reaction) {}
}