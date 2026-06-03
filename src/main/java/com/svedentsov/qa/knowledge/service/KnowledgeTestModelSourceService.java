package com.svedentsov.qa.knowledge.service;

import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class KnowledgeTestModelSourceService {

    private final KnowledgePageRepository knowledgePageRepository;

    public Mono<List<KnowledgePage>> resolveTestModelPagesForFile(UUID fileId) {
        if (fileId == null) {
            return Mono.just(List.of());
        }
        return knowledgePageRepository.findTestModelPagesBySourceFileId(fileId).collectList();
    }

    public Mono<List<KnowledgePage>> resolveTestModelPagesForPage(UUID pageId) {
        if (pageId == null) {
            return Mono.just(List.of());
        }
        return knowledgePageRepository.findById(pageId)
                .flatMap(this::resolveTestModelPagesForPage)
                .defaultIfEmpty(List.of());
    }

    public Mono<List<KnowledgePage>> resolveTraceabilityPagesForPage(UUID pageId) {
        if (pageId == null) {
            return Mono.just(List.of());
        }
        return knowledgePageRepository.findById(pageId)
                .flatMap(page -> resolveTestModelPagesForPage(page)
                        .map(fragments -> fragments.isEmpty() ? List.of(page) : fragments))
                .defaultIfEmpty(List.of());
    }

    public Mono<List<KnowledgePage>> resolveTestModelPagesForPage(KnowledgePage page) {
        if (page == null || page.getId() == null) {
            return Mono.just(List.of());
        }
        return knowledgePageRepository.findTestModelPagesBySourcePageId(page.getId())
                .collectList()
                .flatMap(pageFragments -> {
                    if (!pageFragments.isEmpty() || !isFullFilePage(page) || page.getSourceFileId() == null) {
                        return Mono.just(pageFragments);
                    }
                    return resolveTestModelPagesForFile(page.getSourceFileId());
                });
    }

    public String compileFragments(String sourceTitle, List<KnowledgePage> fragments) {
        StringBuilder content = new StringBuilder();
        content.append("Источник декомпозирован на смысловые фрагменты требований.\n");
        if (hasText(sourceTitle)) {
            content.append("Исходный документ: ").append(sourceTitle.trim()).append("\n");
        }
        content.append("Генерируй тестовую модель по каждому фрагменту отдельно и сохраняй связь с его смыслом.\n\n");

        for (int i = 0; i < fragments.size(); i++) {
            KnowledgePage page = fragments.get(i);
            content.append("[FRAGMENT ").append(i + 1).append("]\n");
            if (page.getId() != null) {
                content.append("KnowledgePageId: ").append(page.getId()).append('\n');
            }
            content.append("Title: ").append(safe(page.getTitle())).append('\n');
            if (hasText(page.getRequirementType())) {
                content.append("RequirementType: ").append(page.getRequirementType().trim()).append('\n');
            }
            if (hasText(page.getRequirementPriority())) {
                content.append("Priority: ").append(page.getRequirementPriority().trim()).append('\n');
            }
            if (page.getClassificationConfidence() != null) {
                content.append("ClassificationConfidence: ").append(page.getClassificationConfidence()).append('\n');
            }
            if (hasText(page.getClassificationReason())) {
                content.append("ClassificationReason: ").append(page.getClassificationReason().trim()).append('\n');
            }
            if (hasText(page.getSourcePath())) {
                content.append("Path: ").append(page.getSourcePath().trim()).append('\n');
            }
            content.append("Content:\n")
                    .append(safe(page.getContent()).trim())
                    .append("\n\n");
        }

        return content.toString().trim();
    }

    private boolean isFullFilePage(KnowledgePage page) {
        return "FULL_FILE".equalsIgnoreCase(page.getSourceFragmentType());
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }
}
