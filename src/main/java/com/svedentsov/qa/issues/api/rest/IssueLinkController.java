package com.svedentsov.qa.issues.api.rest;

import com.svedentsov.qa.issues.api.dto.IssueLinkDto;
import com.svedentsov.qa.issues.application.service.IssueLinkService;
import com.svedentsov.qa.issues.application.service.IssueProjectScopeAuthorizer;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * REST контроллер для управления связями между задачами.
 */
@RestController
@RequestMapping("/api/v1/issues/{IssueId}/links")
@RequiredArgsConstructor
public class IssueLinkController {

    private final IssueLinkService linkService;
    private final SecurityContextAccessor securityContextAccessor;
    private final IssueProjectScopeAuthorizer scopeAuthorizer;

    @GetMapping
    public Flux<IssueLinkDto> getIssueLinks(@PathVariable UUID IssueId) {
        return scopeAuthorizer.requireIssueAccess(IssueId)
                .thenMany(Flux.defer(() -> linkService.getLinksByIssue(IssueId)));
    }

    @PostMapping
    public Mono<IssueLinkDto> createLink(@PathVariable UUID IssueId, @RequestBody IssueLinkDto linkDto) {
        // TODO: Получить пользователя из контекста безопасности
        return scopeAuthorizer.requireIssueAccess(IssueId)
                .then(Mono.defer(() -> scopeAuthorizer.requireIssueAccess(linkDto.getSourceIssueId())))
                .then(Mono.defer(() -> scopeAuthorizer.requireIssueAccess(linkDto.getTargetIssueId())))
                .then(Mono.defer(securityContextAccessor::getCurrentUsername))
                .flatMap(currentUser -> Mono.defer(() -> linkService.createLink(linkDto, currentUser)));
    }

    @DeleteMapping("/{linkId}")
    public Mono<Void> deleteLink(@PathVariable UUID IssueId, @PathVariable UUID linkId) {
        // TODO: Получить пользователя из контекста безопасности
        return scopeAuthorizer.requireIssueAccess(IssueId)
                .then(Mono.defer(securityContextAccessor::getCurrentUsername))
                .flatMap(currentUser -> Mono.defer(() -> linkService.deleteLink(linkId, currentUser)));
    }

    @GetMapping("/blocking")
    public Flux<IssueLinkDto> getBlockingIssues(@PathVariable UUID IssueId) {
        return scopeAuthorizer.requireIssueAccess(IssueId)
                .thenMany(Flux.defer(() -> linkService.getBlockingIssues(IssueId)));
    }

    @GetMapping("/children")
    public Flux<IssueLinkDto> getChildIssues(@PathVariable UUID IssueId) {
        return scopeAuthorizer.requireIssueAccess(IssueId)
                .thenMany(Flux.defer(() -> linkService.getChildIssues(IssueId)));
    }
}
