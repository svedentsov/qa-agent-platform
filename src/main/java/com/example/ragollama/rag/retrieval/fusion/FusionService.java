package com.example.ragollama.rag.retrieval.fusion;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@Slf4j
public class FusionService {

    private static final int RRF_K = 60;

    public List<Document> reciprocalRankFusion(List<List<Document>> documentLists) {
        if (documentLists == null || documentLists.isEmpty()) {
            return List.of();
        }
        Map<String, RrfScore> scores = documentLists.stream()
                .flatMap(list -> {
                    return java.util.stream.IntStream.range(0, list.size())
                            .mapToObj(i -> new RankedDocument(list.get(i), i + 1));
                })
                .collect(Collectors.toMap(
                        rankedDoc -> rankedDoc.document().getId(),
                        rankedDoc -> new RrfScore(rankedDoc.document(), 1.0 / (RRF_K + rankedDoc.rank())),
                        (score1, score2) -> {
                            score1.add(score2.score());
                            return score1;
                        }));

        List<Document> finalDocs = scores.values().stream()
                .sorted(Comparator.comparing(RrfScore::score).reversed())
                .map(RrfScore::document)
                .toList();

        log.info("Слияние результатов завершено. Итоговый список содержит {} уникальных документов.", finalDocs.size());
        return finalDocs;
    }

    private record RankedDocument(Document document, int rank) {
    }

    private static class RrfScore {
        private final Document document;
        private double score;

        RrfScore(Document document, double initialScore) {
            this.document = document;
            this.score = initialScore;
        }

        void add(double value) {
            this.score += value;
        }

        Document document() {
            return document;
        }

        double score() {
            return score;
        }
    }
}
