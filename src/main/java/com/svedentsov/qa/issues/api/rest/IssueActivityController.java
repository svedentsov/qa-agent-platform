package com.svedentsov.qa.issues.api.rest;

import com.svedentsov.qa.issues.api.dto.IssueActivityDto;
import com.svedentsov.qa.issues.application.service.IssueActivityService;
import com.svedentsov.qa.issues.application.service.IssueProjectScopeAuthorizer;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/issues/{issueId}/activity")
@RequiredArgsConstructor
public class IssueActivityController {

    private final IssueActivityService activityService;
    private final IssueProjectScopeAuthorizer scopeAuthorizer;

    @GetMapping
    public Flux<IssueActivityDto> getActivity(@PathVariable UUID issueId) {
        return scopeAuthorizer.requireIssueAccess(issueId)
                .thenMany(Flux.defer(() -> activityService.getActivity(issueId)));
    }
}
