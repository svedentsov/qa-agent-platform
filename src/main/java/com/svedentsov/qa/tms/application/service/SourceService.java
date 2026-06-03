package com.svedentsov.qa.tms.application.service;

import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.service.KnowledgeTestModelSourceService;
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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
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
    private final KnowledgeTestModelSourceService testModelSourceService;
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

                    return knowledgePageMono.flatMap(knowledgePage -> resolveKnowledgeImportSource(knowledgePage, request)
                            .flatMap(importSource -> {
                                TestCaseSource source = TestCaseSource.builder()
                                        .projectId(request.projectId())
                                        .sourceType(TestCaseSource.SourceType.KNOWLEDGE_PAGE)
                                        .knowledgePageId(request.knowledgePageId())
                                        .title(importSource.title())
                                        .content(importSource.content())
                                        .contentHash(importSource.contentHash())
                                        .createdBy(createdBy)
                                        .build();
                                source.setCreatedAt(OffsetDateTime.now());
                                source.setExtractedAt(OffsetDateTime.now());
                                return sourceRepository.save(source);
                            }));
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

    private Mono<KnowledgeImportSource> resolveKnowledgeImportSource(
            KnowledgePage sourcePage,
            ImportFromKnowledgeRequest request
    ) {
        return testModelSourceService.resolveTestModelPagesForPage(sourcePage)
                .map(fragments -> {
                    if (!fragments.isEmpty()) {
                        String sourceTitle = firstText(request.title(), sourcePage.getTitle(), "Knowledge page");
                        String content = testModelSourceService.compileFragments(sourceTitle, fragments);
                        return new KnowledgeImportSource(
                                sourceTitle + " (фрагменты: " + fragments.size() + ")",
                                content,
                                sha256(content)
                        );
                    }

                    String content = firstText(request.content(), sourcePage.getContent(), "");
                    String title = firstText(request.title(), sourcePage.getTitle(), "Knowledge page");
                    return new KnowledgeImportSource(title, content, sha256(content));
                });
    }

    private String firstText(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "";
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm is not available", e);
        }
    }

    private record KnowledgeImportSource(String title, String content, String contentHash) {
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
