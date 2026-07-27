package com.svedentsov.qa.issues.api.rest;

import com.svedentsov.qa.tms.infrastructure.security.CurrentUser;

import com.svedentsov.qa.issues.api.dto.IssueCommentDto;
import com.svedentsov.qa.issues.application.service.IssueCommentService;
import com.svedentsov.qa.issues.application.service.IssueProjectScopeAuthorizer;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * REST контроллер для комментариев к задачам.
 */
@RestController
@RequestMapping("/api/v1/issues/{IssueId}/comments")
@RequiredArgsConstructor
public class IssueCommentController {

    private final IssueCommentService commentService;
    private final IssueProjectScopeAuthorizer scopeAuthorizer;

    @GetMapping
    public Flux<IssueCommentDto> getCommentsByIssue(@PathVariable UUID IssueId) {
        return scopeAuthorizer.requireIssueAccess(IssueId)
                .thenMany(Flux.defer(() -> commentService.getCommentsByIssue(IssueId)));
    }

    @PostMapping
    public Mono<IssueCommentDto> addComment(@PathVariable UUID IssueId,
                                            @RequestBody String content,
                                            @CurrentUser String createdBy) {
        return scopeAuthorizer.requireIssueAccess(IssueId)
                .then(Mono.defer(() -> commentService.addComment(IssueId, content, createdBy)));
    }

    @PutMapping("/{commentId}")
    public Mono<IssueCommentDto> updateComment(@PathVariable UUID IssueId,
                                               @PathVariable UUID commentId,
                                               @RequestBody String content,
                                               @CurrentUser String updatedBy) {
        return scopeAuthorizer.requireIssueAccess(IssueId)
                .then(Mono.defer(() -> commentService.updateComment(commentId, content, updatedBy)));
    }

    @DeleteMapping("/{commentId}")
    public Mono<Void> deleteComment(@PathVariable UUID IssueId,
                                    @PathVariable UUID commentId,
                                    @CurrentUser String deletedBy) {
        // Note: deletedBy parameter is not used in current service implementation
        return scopeAuthorizer.requireIssueAccess(IssueId)
                .then(Mono.defer(() -> commentService.deleteComment(commentId)));
    }
}
