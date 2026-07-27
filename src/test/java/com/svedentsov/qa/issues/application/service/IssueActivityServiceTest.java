package com.svedentsov.qa.issues.application.service;

import com.svedentsov.qa.issues.domain.entity.IssueVersion;
import com.svedentsov.qa.issues.domain.repository.IssueRepository;
import com.svedentsov.qa.issues.domain.repository.IssueVersionRepository;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IssueActivityServiceTest {

    @Test
    void returnsPersistedFieldActivityInRepositoryOrder() {
        IssueRepository issueRepository = mock(IssueRepository.class);
        IssueVersionRepository versionRepository = mock(IssueVersionRepository.class);
        IssueActivityService service = new IssueActivityService(issueRepository, versionRepository);
        UUID issueId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        IssueVersion version = IssueVersion.builder()
                .id(UUID.randomUUID())
                .issueId(issueId)
                .version(3)
                .fieldName("status")
                .oldValue("IN_PROGRESS")
                .newValue("IN_REVIEW")
                .changeType(IssueVersion.ChangeType.STATUS_CHANGED)
                .changedBy(actorId)
                .changedAt(OffsetDateTime.parse("2026-07-27T08:00:00Z"))
                .build();

        when(issueRepository.existsById(issueId)).thenReturn(Mono.just(true));
        when(versionRepository.findAllByIssueIdOrderByVersionDesc(issueId)).thenReturn(Flux.just(version));

        StepVerifier.create(service.getActivity(issueId))
                .assertNext(activity -> {
                    assertThat(activity.issueId()).isEqualTo(issueId);
                    assertThat(activity.version()).isEqualTo(3);
                    assertThat(activity.fieldName()).isEqualTo("status");
                    assertThat(activity.oldValue()).isEqualTo("IN_PROGRESS");
                    assertThat(activity.newValue()).isEqualTo("IN_REVIEW");
                    assertThat(activity.changeType()).isEqualTo("STATUS_CHANGED");
                    assertThat(activity.changedBy()).isEqualTo(actorId);
                })
                .verifyComplete();
    }
}
