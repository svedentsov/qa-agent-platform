package com.svedentsov.qa.pushquality.evaluatorquality.application;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PushGoldenOverlapIndexTest {
    @Test
    void prefixIndexEqualsExhaustiveJaccardIncludingBoundaryAndUnseenFeatures() {
        Random random = new Random(773L);
        List<Set<String>> documents = new ArrayList<>();
        documents.add(Set.of());
        documents.add(tokens(20));
        documents.add(tokens(17));
        for (int index = 0; index < 200; index++) {
            Set<String> features = new HashSet<>();
            int size = 5 + random.nextInt(35);
            while (features.size() < size) {
                features.add("f-" + random.nextInt(100));
            }
            documents.add(Set.copyOf(features));
        }
        var index = new PushGoldenOverlapIndex(documents);
        List<Set<String>> queries = new ArrayList<>(documents);
        for (Set<String> document : documents) {
            Set<String> modified = new HashSet<>(document);
            modified.add("unseen-query-feature");
            queries.add(modified);
            if (document.size() > 1) {
                Set<String> reduced = new HashSet<>(document);
                reduced.remove(reduced.iterator().next());
                queries.add(reduced);
            }
        }
        for (Set<String> query : queries) {
            Map<Integer, Double> exhaustive = new HashMap<>();
            for (int ordinal = 0; ordinal < documents.size(); ordinal++) {
                double similarity = PushGoldenOverlapFingerprint.similarity(
                    query, documents.get(ordinal)
                );
                if (similarity >= PushGoldenOverlapFingerprint.NEAR_MATCH_THRESHOLD) {
                    exhaustive.put(ordinal, similarity);
                }
            }
            assertThat(index.matches(query)).isEqualTo(exhaustive);
        }
        assertThat(index.matches(tokens(17))).containsEntry(1, 0.85);
    }

    @Test
    void handlesThirtySixThousandReferencesAndSixHundredQueries() {
        int referenceCount = 36_000;
        int queryCount = 600;
        List<Set<String>> references = new ArrayList<>(referenceCount);
        for (int reference = 0; reference < referenceCount; reference++) {
            Set<String> features = new HashSet<>();
            for (int shared = 0; shared < 8; shared++) {
                features.add("shared-" + shared);
            }
            for (int feature = 0; feature < 28; feature++) {
                features.add("reference-" + reference + "-feature-" + feature);
            }
            references.add(Set.copyOf(features));
        }
        long started = System.nanoTime();
        var index = new PushGoldenOverlapIndex(references);
        long built = System.nanoTime();
        for (int query = 0; query < queryCount; query++) {
            int expectedReference = query * 60;
            Set<String> features = new HashSet<>(references.get(expectedReference));
            features.add("new-query-word");
            assertThat(index.matches(features))
                .containsOnlyKeys(expectedReference)
                .containsEntry(expectedReference, 36.0 / 37.0);
        }
        long finished = System.nanoTime();
        System.out.printf(
            "Golden near-index benchmark: references=%d queries=%d "
                + "featuresPerReference=36 buildMs=%d queryMs=%d%n",
            referenceCount, queryCount, (built - started) / 1_000_000,
            (finished - built) / 1_000_000
        );
    }

    @Test
    void deduplicatesFeatureSetsButExpandsEveryReferenceOwnerOnMatch() {
        var repeated = Set.of("same-a", "same-b", "same-c");
        var index = new PushGoldenOverlapIndex(List.of(
            repeated, repeated, Set.of(), Set.of()
        ));

        assertThat(index.matches(repeated))
            .containsKeys(0, 1)
            .doesNotContainKeys(2, 3);
        assertThat(index.matches(Set.of()))
            .containsKeys(2, 3)
            .doesNotContainKeys(0, 1);
    }

    private static Set<String> tokens(int count) {
        Set<String> values = new HashSet<>();
        for (int index = 0; index < count; index++) values.add("f-" + index);
        return Set.copyOf(values);
    }
}
