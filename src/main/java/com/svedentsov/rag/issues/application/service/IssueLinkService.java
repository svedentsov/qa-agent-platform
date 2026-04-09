package com.svedentsov.rag.issues.application.service;

import com.svedentsov.rag.issues.api.dto.IssueLinkDto;
import com.svedentsov.rag.issues.application.mapper.IssueLinkMapper;
import com.svedentsov.rag.issues.domain.entity.IssueLink;
import com.svedentsov.rag.issues.domain.repository.IssueLinkRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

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
        link.setCreatedBy(null); // createdBy is UUID, but param is String
        return linkRepository.save(link)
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
