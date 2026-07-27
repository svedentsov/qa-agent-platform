package com.svedentsov.qa.issues.application.service;

import com.svedentsov.qa.issues.application.mapper.IssueCommentMapper;
import com.svedentsov.qa.issues.domain.entity.IssueComment;
import com.svedentsov.qa.issues.domain.repository.IssueCommentRepository;
import com.svedentsov.qa.issues.domain.repository.IssueRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.data.r2dbc.core.ReactiveInsertOperation;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IssueCommentServiceTest {

    @Test
    void persistsAuthenticatedUserIdAsCommentAuthor() {
        IssueCommentRepository commentRepository = mock(IssueCommentRepository.class);
        IssueRepository issueRepository = mock(IssueRepository.class);
        R2dbcEntityTemplate entityTemplate = mock(R2dbcEntityTemplate.class);
        ReactiveInsertOperation.ReactiveInsert<IssueComment> insert =
                mock(ReactiveInsertOperation.ReactiveInsert.class);
        when(entityTemplate.insert(IssueComment.class)).thenReturn(insert);
        when(insert.using(any(IssueComment.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        UUID issueId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(issueRepository.existsById(issueId)).thenReturn(Mono.just(true));

        IssueCommentService service = new IssueCommentService(
                commentRepository,
                issueRepository,
                new IssueCommentMapper(),
                entityTemplate
        );

        StepVerifier.create(service.addComment(issueId, "Граница 37/38 воспроизведена", userId.toString()))
                .assertNext(comment -> {
                    assertThat(comment.IssueId()).isEqualTo(issueId);
                    assertThat(comment.createdBy()).isEqualTo(userId.toString());
                })
                .verifyComplete();

        ArgumentCaptor<IssueComment> captor = ArgumentCaptor.forClass(IssueComment.class);
        verify(insert).using(captor.capture());
        assertThat(captor.getValue().getAuthorId()).isEqualTo(userId);
        assertThat(captor.getValue().getAuthorType()).isEqualTo("HUMAN");
    }
}
