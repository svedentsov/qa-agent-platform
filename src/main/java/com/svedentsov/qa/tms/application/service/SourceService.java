package com.svedentsov.qa.tms.application.service;

import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.tms.api.dto.ImportFromKnowledgeRequest;
import com.svedentsov.qa.tms.api.dto.SourceResponse;
import com.svedentsov.qa.tms.application.mapper.TestCaseMapper;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCaseSource;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseSourceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Сервис для управления источниками требований.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SourceService {
    private static final String REQUIREMENTS_DRAFT_SOURCE_PREFIX = "Requirements draft generation (";

    private final TestCaseProjectRepository projectRepository;
    private final TestCaseSourceRepository sourceRepository;
    private final KnowledgePageRepository knowledgePageRepository;
    private final TestCaseMapper mapper;

    @Transactional
    public Mono<SourceResponse> importFromFile(UUID projectId, String fileName, String content,
                                               String contentHash, String createdBy) {
        return projectRepository.existsById(projectId)
                .flatMap(exists -> {
                    if (Boolean.FALSE.equals(exists)) {
                        return Mono.error(new NotFoundException("Проект не найден: " + projectId));
                    }
                    TestCaseSource source = TestCaseSource.builder()
                            .projectId(projectId)
                            .sourceType(TestCaseSource.SourceType.FILE)
                            .title(fileName)
                            .content(content)
                            .contentHash(contentHash)
                            .createdBy(createdBy)
                            .build();
                    source.setCreatedAt(OffsetDateTime.now());
                    source.setExtractedAt(OffsetDateTime.now());
                    return sourceRepository.save(source);
                })
                .map(source -> {
                    log.info("Импортирован источник из файла: {} (id={})", source.getTitle(), source.getId());
                    return mapper.toSourceResponse(source);
                });
    }

    @Transactional
    public Mono<SourceResponse> importFromKnowledge(ImportFromKnowledgeRequest request, String createdBy) {
        return projectRepository.existsById(request.projectId())
                .flatMap(exists -> {
                    if (Boolean.FALSE.equals(exists)) {
                        return Mono.error(new NotFoundException("Проект не найден: " + request.projectId()));
                    }

                    UUID knowledgePageUuid;
                    try {
                        knowledgePageUuid = UUID.fromString(request.knowledgePageId());
                    } catch (IllegalArgumentException e) {
                        return Mono.error(new IllegalArgumentException(
                                "Неверный формат knowledgePageId: " + request.knowledgePageId()));
                    }

                    Mono<KnowledgePage> knowledgePageMono = knowledgePageRepository.findById(knowledgePageUuid)
                            .switchIfEmpty(Mono.error(new NotFoundException(
                                    "Страница Knowledge не найдена: " + request.knowledgePageId())));

                    return knowledgePageMono.flatMap(knowledgePage -> {
                        String content = request.content() != null && !request.content().isBlank()
                                ? request.content()
                                : knowledgePage.getContent();

                        String title = request.title() != null ? request.title() : knowledgePage.getTitle();

                        String contentHash = String.valueOf(content.hashCode());

                        TestCaseSource source = TestCaseSource.builder()
                                .projectId(request.projectId())
                                .sourceType(TestCaseSource.SourceType.KNOWLEDGE_PAGE)
                                .knowledgePageId(request.knowledgePageId())
                                .title(title)
                                .content(content)
                                .contentHash(contentHash)
                                .createdBy(createdBy)
                                .build();
                        source.setCreatedAt(OffsetDateTime.now());
                        source.setExtractedAt(OffsetDateTime.now());
                        return sourceRepository.save(source);
                    });
                })
                .map(source -> {
                    log.info("Импортирован источник из Knowledge: {} (id={})", source.getTitle(), source.getId());
                    return mapper.toSourceResponse(source);
                });
    }

    public Flux<SourceResponse> getSourcesByProject(UUID projectId) {
        return sourceRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                .filter(source -> !isInternalSyntheticSource(source))
                .map(mapper::toSourceResponse);
    }

    private boolean isInternalSyntheticSource(TestCaseSource source) {
        String title = source.getTitle();
        return title != null && title.startsWith(REQUIREMENTS_DRAFT_SOURCE_PREFIX);
    }

    public Mono<TestCaseSource> getSourceEntity(UUID id) {
        return sourceRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Источник не найден: " + id)));
    }

    @Transactional
    public Mono<Void> deleteSource(UUID id) {
        return sourceRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Источник не найден: " + id)))
                .flatMap(sourceRepository::delete)
                .doOnSuccess(v -> log.info("Источник удален: {}", id));
    }
}
