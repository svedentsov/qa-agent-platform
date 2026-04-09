package com.svedentsov.rag.issues.api.rest;

import com.svedentsov.rag.issues.api.dto.IssueResponse;
import com.svedentsov.rag.issues.api.dto.IssueSearchRequest;
import com.svedentsov.rag.issues.application.mapper.IssueMapper;
import com.svedentsov.rag.issues.application.service.IssueSearchService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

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

    @PostMapping
    public Flux<IssueResponse> searchIssues(@RequestBody IssueSearchRequest request, Pageable pageable) {
        return searchService.searchIssues(request, pageable)
                .map(IssueMapper::toResponse);
    }

    @GetMapping("/overdue/{projectId}")
    public Flux<IssueResponse> getOverdueIssues(@PathVariable UUID projectId) {
        return searchService.findOverdueIssues(projectId)
                .map(IssueMapper::toResponse);
    }

    @GetMapping("/agent/{agentType}")
    public Flux<IssueResponse> getIssuesForAgent(@PathVariable String agentType) {
        return searchService.findIssuesForAgent(agentType)
                .map(IssueMapper::toResponse);
    }
}
