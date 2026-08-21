package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.FrameUnit;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.SelectedUnit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Deterministic proportional stratified probability sampling. */
public final class PushQualitySamplingService {

    public record Sample(
        List<SelectedUnit> units,
        Map<String, Integer> frameByStratum,
        Map<String, Integer> sampleByStratum,
        String method,
        String rngVersion
    ) {
        public Sample {
            units = List.copyOf(units);
            frameByStratum = Map.copyOf(frameByStratum);
            sampleByStratum = Map.copyOf(sampleByStratum);
        }
    }

    public Sample select(List<FrameUnit> frame, int requested, long seed) {
        if (frame == null || frame.isEmpty()) {
            throw new IllegalArgumentException("sampling frame is empty");
        }
        if (requested < 1) {
            throw new IllegalArgumentException("sample target must be positive");
        }
        int target = Math.min(requested, frame.size());
        Map<String, List<FrameUnit>> strata = new LinkedHashMap<>();
        frame.stream()
            .sorted(Comparator.comparing(FrameUnit::stratum)
                .thenComparing(unit -> unit.sourceRowId().toString()))
            .forEach(unit -> strata.computeIfAbsent(
                unit.stratum(), ignored -> new ArrayList<>()
            ).add(unit));

        Map<String, Integer> allocation = proportionalAllocation(strata, target);
        List<SelectedUnit> selected = new ArrayList<>(target);
        for (Map.Entry<String, List<FrameUnit>> entry : strata.entrySet()) {
            List<FrameUnit> units = entry.getValue().stream()
                .sorted(Comparator.comparing(unit -> rank(seed, unit)))
                .toList();
            int count = allocation.get(entry.getKey());
            double probability = count / (double) units.size();
            for (int index = 0; index < count; index++) {
                selected.add(new SelectedUnit(units.get(index), probability, 0));
            }
        }
        selected.sort(Comparator.comparing(unit -> rank(seed, unit.unit())));
        List<SelectedUnit> ordered = new ArrayList<>(selected.size());
        for (int index = 0; index < selected.size(); index++) {
            SelectedUnit value = selected.get(index);
            ordered.add(new SelectedUnit(
                value.unit(), value.inclusionProbability(), index + 1
            ));
        }
        Map<String, Integer> frameCounts = new LinkedHashMap<>();
        strata.forEach((key, values) -> frameCounts.put(key, values.size()));
        return new Sample(
            ordered, frameCounts, allocation,
            "PROPORTIONAL_STRATIFIED_SRS_WITH_LARGEST_REMAINDER",
            "SHA256_RANK_V1"
        );
    }

    private static Map<String, Integer> proportionalAllocation(
        Map<String, List<FrameUnit>> strata,
        int target
    ) {
        int population = strata.values().stream().mapToInt(List::size).sum();
        Map<String, Integer> result = new LinkedHashMap<>();
        Map<String, Double> remainders = new HashMap<>();
        int allocated = 0;
        for (Map.Entry<String, List<FrameUnit>> entry : strata.entrySet()) {
            double exact = target * entry.getValue().size() / (double) population;
            int floor = Math.min(entry.getValue().size(), (int) Math.floor(exact));
            result.put(entry.getKey(), floor);
            remainders.put(entry.getKey(), exact - floor);
            allocated += floor;
        }
        while (allocated < target) {
            String next = strata.keySet().stream()
                .filter(key -> result.get(key) < strata.get(key).size())
                .max(Comparator.<String>comparingDouble(remainders::get)
                    .thenComparing(Comparator.naturalOrder()))
                .orElseThrow();
            result.put(next, result.get(next) + 1);
            remainders.put(next, -1.0);
            allocated++;
        }
        return result;
    }

    private static String rank(long seed, FrameUnit unit) {
        String input = seed + ":" + unit.sourceRunId() + ":"
            + unit.sourceRowId() + ":" + unit.frozenInputHash();
        try {
            return java.util.HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256")
                    .digest(input.getBytes(StandardCharsets.UTF_8))
            );
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
}
