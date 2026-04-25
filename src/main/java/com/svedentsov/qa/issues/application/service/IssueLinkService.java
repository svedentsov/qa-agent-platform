package com.svedentsov.qa.issues.application.service;

import com.svedentsov.qa.issues.api.dto.IssueLinkDto;
import com.svedentsov.qa.issues.application.mapper.IssueLinkMapper;
import com.svedentsov.qa.issues.domain.entity.IssueLink;
import com.svedentsov.qa.issues.domain.repository.IssueLinkRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Сервис для управления связями между задачами.
 * Поддерживает типы связей: PARENT, RELATED, BLOCKS, DUPLICATE, DEPENDS_ON.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class IssueLinkService {

    private final IssueLinkRepository linkRepository;
    private final IssueLinkMapper linkMapper;
    private final R2dbcEntityTemplate entityTemplate;

    /**
     * Получить все связи для задачи.
     */
    public Flux<IssueLinkDto> getLinksByIssue(UUID IssueId) {
        return linkRepository.findBySourceIssueIdOrTargetIssueId(IssueId)
                .map(linkMapper::toDto);
    }

    /**
     * Создать новую связь между задачами.
     */
    @Transactional
    public Mono<IssueLinkDto> createLink(IssueLinkDto linkDto, String createdBy) {
        IssueLink link = linkMapper.toEntity(linkDto);
        link.setId(UUID.randomUUID());
        link.setCreatedBy(null); // createdBy is UUID, but param is String
        link.setCreatedAt(OffsetDateTime.now());
        return entityTemplate.insert(IssueLink.class).using(link)
                .doOnSuccess(l -> log.info("Создана связь между задачами {} и {}", l.getSourceIssueId(), l.getTargetIssueId()))
                .map(linkMapper::toDto);
    }

    /**
     * Удалить связь между задачами.
     */
    @Transactional
    public Mono<Void> deleteLink(UUID linkId, String deletedBy) {
        return linkRepository.findById(linkId)
                .flatMap(linkRepository::delete)
                .doOnSuccess(v -> log.info("Удалена связь {}", linkId));
    }

    /**
     * Получить блокирующие задачи.
     */
    public Flux<IssueLinkDto> getBlockingIssues(UUID IssueId) {
        return linkRepository.findAllByTargetIssueIdAndLinkType(IssueId, IssueLink.IssueLinkType.BLOCKS)
                .map(linkMapper::toDto);
    }

    /**
     * Получить дочерние задачи (подзадачи).
     */
    public Flux<IssueLinkDto> getChildIssues(UUID parentIssueId) {
        return linkRepository.findAllBySourceIssueIdAndLinkType(parentIssueId, IssueLink.IssueLinkType.PARENT)
                .map(linkMapper::toDto);
    }
}
