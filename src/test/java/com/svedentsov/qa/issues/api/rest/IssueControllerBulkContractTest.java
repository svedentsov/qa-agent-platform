package com.svedentsov.qa.issues.api.rest;

import com.svedentsov.qa.issues.api.dto.BulkIssueAssigneeRequest;
import com.svedentsov.qa.issues.api.dto.BulkIssueStatusRequest;
import com.svedentsov.qa.issues.application.service.IssueCrudService;
import com.svedentsov.qa.issues.application.service.IssueProjectScopeAuthorizer;
import com.svedentsov.qa.issues.domain.model.IssueStatus;
import com.svedentsov.qa.shared.exception.NotFoundException;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class IssueControllerBulkContractTest {

    @Test
    void doesNotReadIssuePayloadWhenScopeCheckFails() {
        IssueCrudService service = mock(IssueCrudService.class);
        IssueProjectScopeAuthorizer authorizer = mock(IssueProjectScopeAuthorizer.class);
        IssueController controller = new IssueController(service, authorizer);
        UUID issueId = UUID.randomUUID();
        when(authorizer.requireIssueAccess(issueId))
                .thenReturn(Mono.error(new NotFoundException("Задача не найдена")));

        StepVerifier.create(controller.getIssue(issueId))
                .expectErrorSatisfies(error -> org.assertj.core.api.Assertions.assertThat(error)
                        .isInstanceOf(NotFoundException.class)
                        .hasMessage("Задача не найдена"))
                .verify();

        verifyNoInteractions(service);
    }

    @Test
    void delegatesTypedStatusBodyWithoutQueryParameters() {
        IssueCrudService service = mock(IssueCrudService.class);
        IssueProjectScopeAuthorizer authorizer = mock(IssueProjectScopeAuthorizer.class);
        IssueController controller = new IssueController(service, authorizer);
        List<UUID> ids = List.of(UUID.randomUUID(), UUID.randomUUID());
        String actor = UUID.randomUUID().toString();
        BulkIssueStatusRequest request = new BulkIssueStatusRequest(ids, IssueStatus.IN_REVIEW);
        when(authorizer.requireIssuesAccess(ids)).thenReturn(Mono.empty());
        when(service.bulkUpdateStatus(ids, IssueStatus.IN_REVIEW, actor)).thenReturn(Mono.empty());

        StepVerifier.create(controller.bulkUpdateStatus(request, actor)).verifyComplete();

        verify(service).bulkUpdateStatus(ids, IssueStatus.IN_REVIEW, actor);
    }

    @Test
    void delegatesTypedAssigneeBodyIncludingNullableAssignment() {
        IssueCrudService service = mock(IssueCrudService.class);
        IssueProjectScopeAuthorizer authorizer = mock(IssueProjectScopeAuthorizer.class);
        IssueController controller = new IssueController(service, authorizer);
        List<UUID> ids = List.of(UUID.randomUUID(), UUID.randomUUID());
        String actor = UUID.randomUUID().toString();
        String assigneeId = UUID.randomUUID().toString();
        BulkIssueAssigneeRequest request = new BulkIssueAssigneeRequest(ids, assigneeId);
        when(authorizer.requireIssuesAccess(ids)).thenReturn(Mono.empty());
        when(service.bulkUpdateAssignee(ids, assigneeId, actor)).thenReturn(Mono.empty());

        StepVerifier.create(controller.bulkUpdateAssignee(request, actor)).verifyComplete();

        verify(service).bulkUpdateAssignee(ids, assigneeId, actor);
    }
}
