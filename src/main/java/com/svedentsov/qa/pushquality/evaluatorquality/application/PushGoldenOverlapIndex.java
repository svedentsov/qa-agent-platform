package com.svedentsov.qa.pushquality.evaluatorquality.application;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Exact Jaccard prefix filtering; every retained pair is fully compared. */
final class PushGoldenOverlapIndex {
    private static final double THRESHOLD =
        PushGoldenOverlapFingerprint.NEAR_MATCH_THRESHOLD;

    /**
     * One feature set is indexed once even when the DB contains the same raw
     * value in many independently recorded scopes.  Owners are expanded only
     * when a query actually matches, so a large repeated-reference corpus does
     * not multiply the feature-set memory footprint.
     */
    private final List<Document> documents;
    private final Map<String, List<Integer>> prefixes = new HashMap<>();
    private final List<Integer> emptyDocuments = new ArrayList<>();
    private final Comparator<String> featureOrder;

    private record Document(Set<String> features, List<Integer> owners) {
        private Document {
            features = Set.copyOf(features);
            owners = List.copyOf(owners);
        }
    }

    PushGoldenOverlapIndex(List<Set<String>> documents) {
        Map<Set<String>, List<Integer>> grouped = new HashMap<>();
        for (int index = 0; index < documents.size(); index++) {
            Set<String> features = Set.copyOf(documents.get(index));
            grouped.computeIfAbsent(features, ignored -> new ArrayList<>())
                .add(index);
        }
        this.documents = grouped.entrySet().stream()
            .map(entry -> new Document(entry.getKey(), entry.getValue()))
            .toList();
        Map<String, Integer> frequencies = new HashMap<>();
        this.documents.forEach(document -> document.features().forEach(feature ->
            frequencies.merge(feature, 1, Integer::sum)));
        featureOrder = Comparator
            .comparingInt((String feature) -> frequencies.getOrDefault(feature, 0))
            .thenComparing(Comparator.naturalOrder());
        for (int index = 0; index < this.documents.size(); index++) {
            Set<String> features = this.documents.get(index).features();
            if (features.isEmpty()) {
                emptyDocuments.addAll(this.documents.get(index).owners());
                continue;
            }
            for (String feature : prefix(features)) {
                prefixes.computeIfAbsent(feature, ignored -> new ArrayList<>())
                    .add(index);
            }
        }
    }

    Map<Integer, Double> matches(Set<String> query) {
        Map<Integer, Double> matches = new HashMap<>();
        if (query.isEmpty()) {
            emptyDocuments.forEach(index -> matches.put(index, 1.0));
            return matches;
        }
        Set<Integer> candidates = new HashSet<>();
        for (String feature : prefix(query)) {
            List<Integer> owners = prefixes.get(feature);
            if (owners != null) candidates.addAll(owners);
        }
        for (int index : candidates) {
            Document document = documents.get(index);
            Set<String> candidate = document.features();
            if ((double) Math.min(query.size(), candidate.size())
                / Math.max(query.size(), candidate.size()) < THRESHOLD) {
                continue;
            }
            double similarity = PushGoldenOverlapFingerprint.similarity(
                query, candidate
            );
            if (similarity >= THRESHOLD) {
                document.owners().forEach(owner -> matches.put(owner, similarity));
            }
        }
        return matches;
    }

    private List<String> prefix(Set<String> features) {
        // Jaccard >= t implies overlap >= ceil(t * each set size). Under
        // one total feature order, prefixes of n-ceil(t*n)+1 must intersect.
        // Unseen query features use frequency zero in this same total order.
        int length = features.size()
            - (int) Math.ceil(THRESHOLD * features.size() - 1e-12) + 1;
        return features.stream().sorted(featureOrder).limit(length).toList();
    }
}
