package com.svedentsov.qa.issues.application.service;

import com.svedentsov.qa.issues.api.dto.IssueActivityDto;
import com.svedentsov.qa.issues.domain.repository.IssueRepository;
import com.svedentsov.qa.issues.domain.repository.IssueVersionRepository;
import com.svedentsov.qa.shared.exception.NotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class IssueActivityService {

    private final IssueRepository issueRepository;
    private final IssueVersionRepository versionRepository;

    public Flux<IssueActivityDto> getActivity(UUID issueId) {
        return issueRepository.existsById(issueId)
                .flatMapMany(exists -> exists
                        ? versionRepository.findAllByIssueIdOrderByVersionDesc(issueId)
                        : Flux.error(new NotFoundException("Задача не найдена: " + issueId)))
                .map(version -> new IssueActivityDto(
                        version.getId(),
                        version.getIssueId(),
                        version.getVersion(),
                        version.getFieldName(),
                        version.getOldValue(),
                        version.getNewValue(),
                        version.getChangeType() != null ? version.getChangeType().name() : null,
                        version.getChangedBy(),
                        version.getChangedAt()
                ));
    }
}
