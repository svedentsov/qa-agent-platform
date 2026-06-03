package com.svedentsov.qa.knowledge.agent;

import com.svedentsov.qa.knowledge.agent.model.LoadedKnowledgeDocument;
import com.svedentsov.qa.knowledge.agent.skills.KnowledgeRequirementExtractionSkill;
import com.svedentsov.qa.knowledge.agent.skills.RequirementFragmentReviewSkill;
import com.svedentsov.qa.knowledge.agent.tools.DocumentContentLoaderTool;
import com.svedentsov.qa.knowledge.agent.tools.RequirementFragmentDeduplicatorTool;
import com.svedentsov.qa.knowledge.agent.tools.RequirementFragmentUpsertTool;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionRunRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Slf4j
@Component
@RequiredArgsConstructor
public class RequirementDecompositionOrchestrator {

    public static final String NAME = "requirement-decomposition-orchestrator";

    private final KnowledgeDecompositionRunRepository runRepository;
    private final DocumentContentLoaderTool documentContentLoaderTool;
    private final KnowledgeRequirementExtractionSkill extractionSkill;
    private final RequirementFragmentReviewSkill reviewSkill;
    private final RequirementFragmentDeduplicatorTool deduplicatorTool;
    private final RequirementFragmentUpsertTool upsertTool;

    public Mono<KnowledgeDecompositionRun> execute(KnowledgeDecompositionRun run) {
        return runRepository.markRunning(run.getId())
                .then(documentContentLoaderTool.execute(new DocumentContentLoaderTool.Request(
                        sourceType(run),
                        sourceId(run))))
                .flatMap(document -> executePipeline(run, document))
                .onErrorResume(error -> failRun(run, error));
    }

    private Mono<KnowledgeDecompositionRun> executePipeline(
            KnowledgeDecompositionRun run,
            LoadedKnowledgeDocument document) {

        return extractionSkill.execute(new KnowledgeRequirementExtractionSkill.Context(
                        document.title(),
                        document.content()))
                .flatMap(extraction -> reviewSkill.execute(extraction.fragments())
                        .flatMap(review -> deduplicatorTool.execute(new RequirementFragmentDeduplicatorTool.Request(
                                        sourceType(run),
                                        sourceId(run),
                                        review.acceptedFragments()))
                                .flatMap(deduplicated -> upsertFragments(run, deduplicated)
                                        .flatMap(upserts -> completeRun(run, extraction, review, upserts)))));
    }

    private Mono<List<RequirementFragmentUpsertTool.Result>> upsertFragments(
            KnowledgeDecompositionRun run,
            List<RequirementFragmentDeduplicatorTool.DeduplicatedFragment> fragments) {

        return Flux.fromIterable(fragments)
                .concatMap(fragment -> upsertTool.execute(new RequirementFragmentUpsertTool.Request(
                                run.getId(),
                                sourceType(run),
                                sourceId(run),
                                run.getSpaceId(),
                                fragment))
                        .onErrorResume(error -> Mono.just(RequirementFragmentUpsertTool.Result.error(
                                fragment.fragment().title() + ": " + error.getMessage()))))
                .collectList();
    }

    private Mono<KnowledgeDecompositionRun> completeRun(
            KnowledgeDecompositionRun run,
            KnowledgeRequirementExtractionSkill.Result extraction,
            RequirementFragmentReviewSkill.Result review,
            List<RequirementFragmentUpsertTool.Result> upserts) {

        int created = (int) upserts.stream().filter(RequirementFragmentUpsertTool.Result::created).count();
        int updated = (int) upserts.stream()
                .filter(result -> !result.created() && result.errorMessage() == null && !result.skipped())
                .count();
        List<String> errors = new ArrayList<>();
        errors.addAll(extraction.errors());
        errors.addAll(review.errors());
        upserts.stream()
                .map(RequirementFragmentUpsertTool.Result::errorMessage)
                .filter(Objects::nonNull)
                .filter(error -> !error.isBlank())
                .forEach(errors::add);

        int skipped = review.skippedCount()
                + (int) upserts.stream().filter(RequirementFragmentUpsertTool.Result::skipped).count();
        int errorCount = errors.size();
        String status = review.acceptedFragments().isEmpty() && errorCount > 0
                ? KnowledgeDecompositionRun.STATUS_FAILED
                : KnowledgeDecompositionRun.STATUS_COMPLETED;
        String errorMessage = errors.isEmpty() ? null : summarizeErrors(errors);

        return runRepository.updateResult(
                        run.getId(),
                        status,
                        extraction.fragments().size(),
                        created,
                        updated,
                        skipped,
                        errorCount,
                        errorMessage)
                .then(runRepository.findById(run.getId()));
    }

    private Mono<KnowledgeDecompositionRun> failRun(KnowledgeDecompositionRun run, Throwable error) {
        String message = error.getMessage() == null ? error.toString() : error.getMessage();
        log.warn("Knowledge decomposition run {} failed: {}", run.getId(), message, error);
        return runRepository.updateResult(
                        run.getId(),
                        KnowledgeDecompositionRun.STATUS_FAILED,
                        0,
                        0,
                        0,
                        0,
                        1,
                        message)
                .then(runRepository.findById(run.getId()));
    }

    private String summarizeErrors(List<String> errors) {
        return String.join("; ", errors.stream()
                .filter(Objects::nonNull)
                .filter(error -> !error.isBlank())
                .limit(5)
                .toList());
    }

    private String sourceType(KnowledgeDecompositionRun run) {
        if (run.getSourceType() == null || run.getSourceType().isBlank()) {
            return KnowledgeDecompositionRun.SOURCE_TYPE_FILE;
        }
        return run.getSourceType();
    }

    private java.util.UUID sourceId(KnowledgeDecompositionRun run) {
        if (run.getSourceId() != null) {
            return run.getSourceId();
        }
        return run.getFileId();
    }
}
