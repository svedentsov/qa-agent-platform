package com.svedentsov.qa.issues.api.rest;

import com.svedentsov.qa.issues.api.dto.IssueResponse;
import com.svedentsov.qa.issues.api.dto.IssueSearchRequest;
import com.svedentsov.qa.issues.application.mapper.IssueMapper;
import com.svedentsov.qa.issues.application.service.IssueProjectScopeAuthorizer;
import com.svedentsov.qa.issues.application.service.IssueSearchService;
import com.svedentsov.qa.issues.domain.entity.Issue;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/**
 * REST контроллер для поиска и фильтрации задач.
 */
@RestController
@RequestMapping("/api/v1/issues/search")
@RequiredArgsConstructor
public class IssueSearchController {

    private final IssueSearchService searchService;
    private final IssueMapper IssueMapper;
    private final IssueProjectScopeAuthorizer scopeAuthorizer;

    @PostMapping
    public Mono<ResponseEntity<PageResponse>> searchIssues(@RequestBody IssueSearchRequest request) {
        Pageable pageable = PageRequest.of(
                request.getPage(),
                request.getSize(),
                Sort.by(Sort.Direction.fromString(request.getSortDir()), request.getSort())
        );
        Mono<Void> scopeCheck = request.getProjectId() == null
                ? scopeAuthorizer.requireGlobalAccess()
                : scopeAuthorizer.requireProjectAccess(request.getProjectId());
        return scopeCheck.then(Mono.defer(() -> searchService.searchIssues(request, pageable)
                .collectList()
                .zipWith(searchService.countIssues(request))
                .map(tuple -> {
                    List<Issue> issues = tuple.getT1();
                    List<IssueResponse> content = issues.stream()
                            .map(IssueMapper::toResponse)
                            .toList();
                    long totalElements = tuple.getT2();
                    int totalPages = (int) Math.ceil((double) totalElements / request.getSize());
                    return ResponseEntity.ok(new PageResponse(content, totalElements, totalPages));
                })));
    }

    @GetMapping("/overdue/{projectId}")
    public Mono<List<IssueResponse>> getOverdueIssues(@PathVariable UUID projectId) {
        return scopeAuthorizer.requireProjectAccess(projectId)
                .thenMany(reactor.core.publisher.Flux.defer(() -> searchService.findOverdueIssues(projectId)))
                .map(IssueMapper::toResponse)
                .collectList();
    }

    @GetMapping("/agent/{agentType}")
    public Mono<List<IssueResponse>> getIssuesForAgent(@PathVariable String agentType) {
        return searchService.findIssuesForAgent(agentType)
                .filterWhen(issue -> scopeAuthorizer.canAccessProject(issue.getProjectId()))
                .map(IssueMapper::toResponse)
                .collectList();
    }

    public record PageResponse(List<IssueResponse> content, long totalElements, int totalPages) {}
}
