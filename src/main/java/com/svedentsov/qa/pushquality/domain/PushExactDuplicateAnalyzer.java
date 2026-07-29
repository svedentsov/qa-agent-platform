package com.svedentsov.qa.pushquality.domain;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class PushExactDuplicateAnalyzer {

    public static final String VERSION = "exact-corpus-analysis-v1";

    public CorpusAnalysis analyze(List<CorpusRow> rows) {
        List<CorpusRow> ordered = rows == null
                ? List.of()
                : rows.stream().sorted(Comparator.comparingInt(CorpusRow::rowNumber)).toList();
        validateUnique(ordered);
        Map<String, List<CorpusRow>> contentGroups = group(ordered, CorpusRow::contentHash);
        Map<String, List<CorpusRow>> recipientGroups = group(
                ordered,
                CorpusRow::userIdHmac
        );
        Map<UUID, RowDuplicateSignal> signals = new LinkedHashMap<>();
        for (CorpusRow row : ordered) {
            List<CorpusRow> exact = contentGroups.get(row.contentHash());
            List<CorpusRow> recipients = recipientGroups.get(row.userIdHmac());
            signals.put(row.rowId(), new RowDuplicateSignal(
                    row.rowId(),
                    exact.size() > 1 ? groupFingerprint("CONTENT", row.contentHash()) : null,
                    exact.size(),
                    recipients.size() > 1
                            ? groupFingerprint("RECIPIENT", row.userIdHmac())
                            : null,
                    recipients.size()
            ));
        }
        return new CorpusAnalysis(
                VERSION,
                ordered.size(),
                groupCount(contentGroups),
                groupCount(recipientGroups),
                List.copyOf(signals.values())
        );
    }

    private static Map<String, List<CorpusRow>> group(
            List<CorpusRow> rows,
            java.util.function.Function<CorpusRow, String> key
    ) {
        Map<String, List<CorpusRow>> groups = new HashMap<>();
        for (CorpusRow row : rows) {
            groups.computeIfAbsent(key.apply(row), ignored -> new ArrayList<>()).add(row);
        }
        return groups;
    }

    private static int groupCount(Map<String, List<CorpusRow>> groups) {
        return Math.toIntExact(groups.values().stream()
                .filter(group -> group.size() > 1)
                .count());
    }

    private static void validateUnique(List<CorpusRow> rows) {
        Set<UUID> ids = new HashSet<>();
        Set<Integer> numbers = new HashSet<>();
        for (CorpusRow row : rows) {
            if (!ids.add(row.rowId()) || !numbers.add(row.rowNumber())) {
                throw new IllegalArgumentException("corpus rows must be unique");
            }
        }
    }

    private static String groupFingerprint(String kind, String hash) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] version = VERSION.getBytes(StandardCharsets.US_ASCII);
            digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(version.length).array());
            digest.update(version);
            digest.update(kind.getBytes(StandardCharsets.US_ASCII));
            digest.update(hash.getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception exception) {
            throw new IllegalStateException("Could not fingerprint duplicate group", exception);
        }
    }

    public record CorpusRow(
            UUID rowId,
            int rowNumber,
            String userIdHmac,
            String contentHash
    ) {

        public CorpusRow {
            if (rowId == null || rowNumber < 1) {
                throw new IllegalArgumentException("invalid corpus row identity");
            }
            requireHash(userIdHmac, "userIdHmac");
            requireHash(contentHash, "contentHash");
        }
    }

    public record RowDuplicateSignal(
            UUID rowId,
            String exactContentGroupFingerprint,
            int exactContentGroupSize,
            String recipientGroupFingerprint,
            int recipientGroupSize
    ) {

        public RowDuplicateSignal {
            if (rowId == null || exactContentGroupSize < 1 || recipientGroupSize < 1) {
                throw new IllegalArgumentException("invalid duplicate signal");
            }
            optionalHash(exactContentGroupFingerprint, "exactContentGroupFingerprint");
            optionalHash(recipientGroupFingerprint, "recipientGroupFingerprint");
            if ((exactContentGroupSize == 1) != (exactContentGroupFingerprint == null)
                    || (recipientGroupSize == 1) != (recipientGroupFingerprint == null)) {
                throw new IllegalArgumentException("duplicate group fingerprint mismatch");
            }
        }

        public boolean exactDuplicate() {
            return exactContentGroupSize > 1;
        }

        public boolean duplicateRecipient() {
            return recipientGroupSize > 1;
        }
    }

    public record CorpusAnalysis(
            String analysisVersion,
            int totalRows,
            int exactDuplicateGroupCount,
            int duplicateRecipientGroupCount,
            List<RowDuplicateSignal> rowSignals
    ) {

        public CorpusAnalysis {
            if (!VERSION.equals(analysisVersion)
                    || totalRows < 0
                    || exactDuplicateGroupCount < 0
                    || duplicateRecipientGroupCount < 0) {
                throw new IllegalArgumentException("invalid corpus analysis");
            }
            rowSignals = List.copyOf(rowSignals);
            if (rowSignals.size() != totalRows) {
                throw new IllegalArgumentException("corpus signal coverage is incomplete");
            }
        }
    }

    private static void optionalHash(String value, String name) {
        if (value != null) {
            requireHash(value, name);
        }
    }

    private static void requireHash(String value, String name) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(name + " must be lowercase SHA-256");
        }
    }
}
