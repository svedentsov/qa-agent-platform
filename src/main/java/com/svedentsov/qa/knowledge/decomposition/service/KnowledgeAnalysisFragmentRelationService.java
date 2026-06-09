package com.svedentsov.qa.knowledge.decomposition.service;

import com.svedentsov.qa.knowledge.analysis.domain.KnowledgeAnalysisFragment;
import com.svedentsov.qa.knowledge.analysis.domain.KnowledgeAnalysisFragmentRelation;
import com.svedentsov.qa.knowledge.analysis.dto.KnowledgeAnalysisFragmentRelationDto;
import com.svedentsov.qa.knowledge.analysis.repository.KnowledgeAnalysisFragmentRelationRepository;
import com.svedentsov.qa.knowledge.analysis.repository.KnowledgeAnalysisFragmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class KnowledgeAnalysisFragmentRelationService {

    private final KnowledgeAnalysisFragmentRepository fragmentRepository;
    private final KnowledgeAnalysisFragmentRelationRepository relationRepository;

    public Flux<KnowledgeAnalysisFragmentRelationDto> listRelations(UUID runId) {
        return relationRepository.findByRunId(runId)
                .map(KnowledgeAnalysisFragmentRelationDto::from);
    }

    public Mono<List<KnowledgeAnalysisFragmentRelationDto>> rebuildRelations(UUID runId) {
        return fragmentRepository.findByRunIdOrderBySourceOrderAscTitleAsc(runId)
                .collectList()
                .flatMap(fragments -> relationRepository.deleteByRunId(runId)
                        .thenMany(Flux.fromIterable(buildRelations(runId, fragments))
                                .concatMap(relationRepository::save))
                        .map(KnowledgeAnalysisFragmentRelationDto::from)
                        .collectList());
    }

    private List<KnowledgeAnalysisFragmentRelation> buildRelations(
            UUID runId,
            List<KnowledgeAnalysisFragment> fragments) {

        List<KnowledgeAnalysisFragmentRelation> relations = new ArrayList<>();
        Map<String, KnowledgeAnalysisFragment> byHash = new LinkedHashMap<>();

        for (KnowledgeAnalysisFragment fragment : fragments) {
            if (!hasText(fragment.getContentHash())) {
                continue;
            }
            KnowledgeAnalysisFragment previous = byHash.putIfAbsent(fragment.getContentHash(), fragment);
            if (previous != null && bothPersistable(previous, fragment)) {
                relations.add(relation(runId, fragment, previous, "DUPLICATES", 0.98,
                        "Совпадает contentHash, фрагменты описывают один и тот же смысловой блок."));
            }
        }

        for (int i = 0; i < fragments.size(); i++) {
            for (int j = i + 1; j < fragments.size(); j++) {
                KnowledgeAnalysisFragment left = fragments.get(i);
                KnowledgeAnalysisFragment right = fragments.get(j);
                if (!bothPersistable(left, right) || isDuplicatePair(relations, left, right)) {
                    continue;
                }
                RelationCandidate candidate = classifyRelation(left, right);
                if (candidate != null) {
                    relations.add(relation(runId, left, right, candidate.type(), candidate.confidence(), candidate.reason()));
                }
            }
        }

        return relations;
    }

    private RelationCandidate classifyRelation(KnowledgeAnalysisFragment left, KnowledgeAnalysisFragment right) {
        String leftType = type(left);
        String rightType = type(right);
        double similarity = tokenSimilarity(left, right);

        if (similarity >= 0.78) {
            return new RelationCandidate("DUPLICATES", confidence(similarity, 0.78),
                    "Высокая семантическая похожесть title/content указывает на вероятный дубликат.");
        }
        if (similarity < 0.18 && !nearInSource(left, right)) {
            return null;
        }
        if (isWorkflow(leftType) && "API_CONTRACT".equals(rightType) || isWorkflow(rightType) && "API_CONTRACT".equals(leftType)) {
            return new RelationCandidate("CALLS_API", confidence(similarity, 0.72),
                    "Процессный фрагмент связан с API-контрактом по источнику или общим терминам.");
        }
        if (isWorkflow(leftType) && "CONFIGURATION".equals(rightType) || isWorkflow(rightType) && "CONFIGURATION".equals(leftType)) {
            return new RelationCandidate("USES_CONFIGURATION", confidence(similarity, 0.68),
                    "Процессный фрагмент зависит от конфигурации или feature flag.");
        }
        if ("INTEGRATION_FLOW".equals(leftType) && "INTEGRATION_EVENT".equals(rightType)
                || "INTEGRATION_FLOW".equals(rightType) && "INTEGRATION_EVENT".equals(leftType)) {
            return new RelationCandidate("PRODUCES_EVENT", confidence(similarity, 0.70),
                    "Интеграционный поток связан с событием или асинхронным контрактом.");
        }
        if ("DATA_CONTRACT".equals(leftType) && "API_CONTRACT".equals(rightType)
                || "DATA_CONTRACT".equals(rightType) && "API_CONTRACT".equals(leftType)) {
            return new RelationCandidate("IMPLEMENTS", confidence(similarity, 0.66),
                    "Контракт данных используется API-контрактом.");
        }
        if (similarity >= 0.42) {
            return new RelationCandidate("RELATED_TO", confidence(similarity, 0.60),
                    "Фрагменты имеют заметное пересечение терминов и должны рассматриваться вместе.");
        }
        return null;
    }

    private KnowledgeAnalysisFragmentRelation relation(
            UUID runId,
            KnowledgeAnalysisFragment source,
            KnowledgeAnalysisFragment target,
            String type,
            double confidence,
            String reason) {

        return KnowledgeAnalysisFragmentRelation.builder()
                .runId(runId)
                .sourceFragmentId(source.getId())
                .targetFragmentId(target.getId())
                .relationType(type)
                .confidence(Math.round(confidence * 100.0) / 100.0)
                .reason(reason)
                .build();
    }

    private boolean bothPersistable(KnowledgeAnalysisFragment left, KnowledgeAnalysisFragment right) {
        return left.getId() != null
                && right.getId() != null
                && !KnowledgeAnalysisFragment.REVIEW_REJECTED.equals(left.getReviewStatus())
                && !KnowledgeAnalysisFragment.REVIEW_REJECTED.equals(right.getReviewStatus());
    }

    private boolean isDuplicatePair(
            List<KnowledgeAnalysisFragmentRelation> relations,
            KnowledgeAnalysisFragment left,
            KnowledgeAnalysisFragment right) {

        return relations.stream().anyMatch(relation ->
                "DUPLICATES".equals(relation.getRelationType())
                        && ((left.getId().equals(relation.getSourceFragmentId()) && right.getId().equals(relation.getTargetFragmentId()))
                        || (right.getId().equals(relation.getSourceFragmentId()) && left.getId().equals(relation.getTargetFragmentId()))));
    }

    private double tokenSimilarity(KnowledgeAnalysisFragment left, KnowledgeAnalysisFragment right) {
        Set<String> leftTokens = semanticTokens(left);
        Set<String> rightTokens = semanticTokens(right);
        if (leftTokens.isEmpty() || rightTokens.isEmpty()) {
            return 0.0;
        }
        Set<String> intersection = new HashSet<>(leftTokens);
        intersection.retainAll(rightTokens);
        Set<String> union = new HashSet<>(leftTokens);
        union.addAll(rightTokens);
        return (double) intersection.size() / union.size();
    }

    private Set<String> semanticTokens(KnowledgeAnalysisFragment fragment) {
        Set<String> result = new HashSet<>();
        result.addAll(tokens(fragment.getTitle()));
        result.addAll(tokens(fragment.getContent()));
        result.addAll(tokens(fragment.getSourcePath()));
        result.addAll(bigrams(fragment.getTitle()));
        result.addAll(bigrams(fragment.getContent()));
        return result;
    }

    private Set<String> tokens(String text) {
        if (!hasText(text)) {
            return Set.of();
        }
        Set<String> tokens = new HashSet<>();
        for (String token : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}_-]+")) {
            if (token.length() >= 4) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    private Set<String> bigrams(String text) {
        if (!hasText(text)) {
            return Set.of();
        }
        List<String> baseTokens = tokens(text).stream().sorted().toList();
        if (baseTokens.size() < 2) {
            return Set.of();
        }
        Set<String> result = new HashSet<>();
        for (int i = 0; i < baseTokens.size() - 1; i++) {
            result.add(baseTokens.get(i) + "::" + baseTokens.get(i + 1));
        }
        return result;
    }

    private boolean nearInSource(KnowledgeAnalysisFragment left, KnowledgeAnalysisFragment right) {
        if (left.getSourceOrder() == null || right.getSourceOrder() == null) {
            return false;
        }
        return Math.abs(left.getSourceOrder() - right.getSourceOrder()) <= 2;
    }

    private boolean isWorkflow(String type) {
        return "WORKFLOW".equals(type) || "INTEGRATION_FLOW".equals(type);
    }

    private String type(KnowledgeAnalysisFragment fragment) {
        return fragment.getFragmentType() == null
                ? ""
                : fragment.getFragmentType().trim().toUpperCase(Locale.ROOT);
    }

    private double confidence(double similarity, double base) {
        return Math.min(0.95, base + Math.max(0.0, similarity) * 0.25);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private record RelationCandidate(String type, double confidence, String reason) {
    }
}
