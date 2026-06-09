package com.svedentsov.qa.knowledge.agent.tools;

import com.svedentsov.qa.knowledge.agent.model.RequirementFragment;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.tms.agent.tools.AgentTool;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class RequirementFragmentDeduplicatorTool implements AgentTool<
        RequirementFragmentDeduplicatorTool.Request,
        List<RequirementFragmentDeduplicatorTool.DeduplicatedFragment>> {

    public static final String NAME = "requirement-fragment-deduplicator-tool";

    private final KnowledgePageRepository knowledgePageRepository;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Finds existing requirement fragment pages by source identity or content hash.";
    }

    @Override
    public Mono<List<DeduplicatedFragment>> execute(Request request) {
        return Flux.fromIterable(request.fragments())
                .concatMap(fragment -> findExisting(request, fragment)
                        .map(existing -> new DeduplicatedFragment(fragment, existing))
                        .defaultIfEmpty(new DeduplicatedFragment(fragment, null)))
                .collectList();
    }

    private Mono<KnowledgePage> findExisting(Request request, RequirementFragment fragment) {
        if (KnowledgeDecompositionRun.SOURCE_TYPE_PAGE.equals(request.sourceType())) {
            return findExistingByPage(request.sourceId(), fragment);
        }
        return findExistingByFile(request.sourceId(), fragment);
    }

    private Mono<KnowledgePage> findExistingByFile(UUID fileId, RequirementFragment fragment) {
        Mono<KnowledgePage> byFragmentId = hasText(fragment.sourceFragmentId())
                ? knowledgePageRepository.findBySourceFileIdAndSourceFragmentId(fileId, fragment.sourceFragmentId())
                : Mono.empty();
        Mono<KnowledgePage> byHash = hasText(fragment.contentHash())
                ? findByFileHash(fileId, fragment)
                : Mono.empty();
        Mono<KnowledgePage> byOrder = fragment.order() > 0
                ? knowledgePageRepository.findLatestBySourceFileIdAndSourceFragmentTypeAndSourceOrder(
                fileId, sourceFragmentType(fragment), fragment.order())
                : Mono.empty();
        return byFragmentId.switchIfEmpty(byHash).switchIfEmpty(byOrder);
    }

    private Mono<KnowledgePage> findExistingByPage(UUID pageId, RequirementFragment fragment) {
        Mono<KnowledgePage> byFragmentId = hasText(fragment.sourceFragmentId())
                ? knowledgePageRepository.findBySourcePageIdAndSourceFragmentId(pageId, fragment.sourceFragmentId())
                : Mono.empty();
        Mono<KnowledgePage> byHash = hasText(fragment.contentHash())
                ? findByPageHash(pageId, fragment)
                : Mono.empty();
        Mono<KnowledgePage> byOrder = fragment.order() > 0
                ? knowledgePageRepository.findLatestBySourcePageIdAndSourceFragmentTypeAndSourceOrder(
                pageId, sourceFragmentType(fragment), fragment.order())
                : Mono.empty();
        return byFragmentId.switchIfEmpty(byHash).switchIfEmpty(byOrder);
    }

    private String sourceFragmentType(RequirementFragment fragment) {
        return hasText(fragment.fragmentType()) ? fragment.fragmentType() : "REQUIREMENT";
    }

    private Mono<KnowledgePage> findByFileHash(UUID fileId, RequirementFragment fragment) {
        if (!hasText(fragment.categoryKey())) {
            return knowledgePageRepository.findLatestBySourceFileIdAndSourceContentHash(fileId, fragment.contentHash());
        }
        return knowledgePageRepository.findLatestBySourceFileIdAndSourceContentHashAndCategoryKey(
                        fileId,
                        fragment.contentHash(),
                        fragment.categoryKey())
                .switchIfEmpty(knowledgePageRepository.findLatestBySourceFileIdAndSourceContentHash(fileId, fragment.contentHash()));
    }

    private Mono<KnowledgePage> findByPageHash(UUID pageId, RequirementFragment fragment) {
        if (!hasText(fragment.categoryKey())) {
            return knowledgePageRepository.findLatestBySourcePageIdAndSourceContentHash(pageId, fragment.contentHash());
        }
        return knowledgePageRepository.findLatestBySourcePageIdAndSourceContentHashAndCategoryKey(
                        pageId,
                        fragment.contentHash(),
                        fragment.categoryKey())
                .switchIfEmpty(knowledgePageRepository.findLatestBySourcePageIdAndSourceContentHash(pageId, fragment.contentHash()));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public record Request(
            String sourceType,
            UUID sourceId,
            List<RequirementFragment> fragments
    ) {
    }

    public record DeduplicatedFragment(
            RequirementFragment fragment,
            KnowledgePage existingPage
    ) {
    }
}
