package com.svedentsov.qa.issues.application.service;

import com.svedentsov.qa.issues.api.dto.IssueCommentDto;
import com.svedentsov.qa.issues.api.dto.IssueResponse;
import com.svedentsov.qa.issues.domain.model.IssueStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Atomic application boundary for exact issue mutations initiated by the agent runtime.
 */
@Service
@RequiredArgsConstructor
public class IssueAgentCommandService {

    private final IssueCrudService issueCrudService;
    private final IssueCommentService issueCommentService;

    @Transactional
    public Mono<StatusCommentMutation> changeStatusAndAddComment(
            UUID issueId,
            IssueStatus targetStatus,
            String comment,
            String actorId
    ) {
        return issueCrudService.getIssue(issueId)
                .flatMap(before -> issueCrudService.changeStatus(issueId, targetStatus, actorId)
                        .flatMap(after -> addComment(issueId, comment, actorId)
                                .map(savedComment -> new StatusCommentMutation(
                                        before,
                                        after,
                                        savedComment
                                ))));
    }

    private Mono<IssueCommentDto> addComment(UUID issueId, String comment, String actorId) {
        if (comment == null || comment.isBlank()) {
            return Mono.just(new IssueCommentDto(
                    null,
                    issueId,
                    "",
                    null,
                    null,
                    null,
                    null
            ));
        }
        return issueCommentService.addComment(issueId, comment.trim(), actorId);
    }

    public record StatusCommentMutation(
            IssueResponse before,
            IssueResponse after,
            IssueCommentDto comment
    ) {
    }
}
