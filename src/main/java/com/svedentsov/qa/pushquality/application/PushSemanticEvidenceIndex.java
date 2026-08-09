package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * One canonical, label-independent evidence index shared by prompt projection
 * and output validation.
 */
final class PushSemanticEvidenceIndex {

    static final String VERSION = "push-semantic-evidence-index-v5";
    private static final int MAX_INDEXED_FIELD_CODE_POINTS = 4_096;
    private static final int MAX_PHRASE_WINDOWS = 48;
    private static final int MAX_PHRASE_TOKENS = 16;
    private static final int MAX_PHRASE_WINDOW_CODE_POINTS = 160;

    private PushSemanticEvidenceIndex() {
    }

    static FieldIndex index(
            SemanticContentField field,
            String source
    ) {
        SemanticContentField requiredField = Objects.requireNonNull(
                field,
                "field"
        );
        String requiredSource = Objects.requireNonNull(source, "source");
        int codePointLength = requiredSource.codePointCount(
                0,
                requiredSource.length()
        );
        if (codePointLength > MAX_INDEXED_FIELD_CODE_POINTS) {
            return new FieldIndex(
                    codePointLength,
                    false,
                    List.of(),
                    List.of(),
                    false
            );
        }
        List<Segment> segments = segments(requiredSource, codePointLength);
        WindowCollector windows = new WindowCollector(
                requiredField,
                requiredSource
        );
        List<Integer> tokens = tokenSegments(segments);

        // Every atomic token is addressable, including a lone emoji.
        tokens.forEach(token -> windows.add(
                segments.get(token).startCodePoint(),
                segments.get(token).endCodePoint()
        ));

        // Give complete clause prefixes/suffixes priority over the bounded
        // n-gram expansion. This preserves long, human-readable evidence
        // without using any oracle label or expected span.
        for (int position = 0; position < tokens.size(); position++) {
            int previousBoundary = previousBoundary(
                    position,
                    tokens,
                    segments
            );
            int nextBoundary = nextBoundary(
                    position,
                    tokens,
                    segments
            );
            windows.add(
                    segments.get(tokens.get(previousBoundary)).startCodePoint(),
                    segments.get(tokens.get(position)).endCodePoint()
            );
            windows.add(
                    segments.get(tokens.get(position)).startCodePoint(),
                    segments.get(tokens.get(nextBoundary)).endCodePoint()
            );
            int firstContent = firstContentToken(tokens, segments);
            int lastContent = lastContentToken(tokens, segments);
            windows.add(
                    segments.get(tokens.get(firstContent)).startCodePoint(),
                    segments.get(tokens.get(position)).endCodePoint()
            );
            windows.add(
                    segments.get(tokens.get(position)).startCodePoint(),
                    segments.get(tokens.get(lastContent)).endCodePoint()
            );
        }

        // Fill the remaining bounded index evenly by phrase length, so later
        // text is not starved by all prefixes from the beginning of a field.
        for (int length = 2; length <= MAX_PHRASE_TOKENS; length++) {
            for (int start = 0; start + length <= tokens.size(); start++) {
                int first = tokens.get(start);
                int last = tokens.get(start + length - 1);
                windows.add(
                        segments.get(first).startCodePoint(),
                        segments.get(last).endCodePoint()
                );
            }
        }
        return new FieldIndex(
                codePointLength,
                true,
                segments,
                windows.values(),
                !windows.truncated()
        );
    }

    static List<EvidenceSpan> configurableEvaluatorWindows(
            SemanticContentItem content
    ) {
        SemanticContentItem required = Objects.requireNonNull(
                content,
                "content"
        );
        List<EvidenceSpan> result = new ArrayList<>();
        result.addAll(index(
                SemanticContentField.TITLE,
                required.title()
        ).phraseWindows());
        result.addAll(index(
                SemanticContentField.DESCRIPTION,
                required.description()
        ).phraseWindows());
        return List.copyOf(result);
    }

    private static List<Segment> segments(
            String source,
            int codePointLength
    ) {
        if (codePointLength == 0) {
            return List.of();
        }
        List<Segment> result = new ArrayList<>();
        int segmentStart = 0;
        int previousClass = codePointClass(source.codePointAt(0));
        for (int offset = 1; offset < codePointLength; offset++) {
            int utf16Offset = source.offsetByCodePoints(0, offset);
            int currentClass = codePointClass(
                    source.codePointAt(utf16Offset)
            );
            if (currentClass != previousClass) {
                result.add(segment(
                        source,
                        segmentStart,
                        offset,
                        previousClass
                ));
                segmentStart = offset;
                previousClass = currentClass;
            }
        }
        result.add(segment(
                source,
                segmentStart,
                codePointLength,
                previousClass
        ));
        return List.copyOf(result);
    }

    private static Segment segment(
            String source,
            int startCodePoint,
            int endCodePoint,
            int characterClass
    ) {
        int start = source.offsetByCodePoints(0, startCodePoint);
        int end = source.offsetByCodePoints(0, endCodePoint);
        return new Segment(
                startCodePoint,
                endCodePoint,
                source.substring(start, end),
                characterClass
        );
    }

    private static List<Integer> tokenSegments(List<Segment> segments) {
        List<Integer> result = new ArrayList<>();
        for (int index = 0; index < segments.size(); index++) {
            if (segments.get(index).characterClass() != 0) {
                result.add(index);
            }
        }
        return List.copyOf(result);
    }

    private static int previousBoundary(
            int position,
            List<Integer> tokens,
            List<Segment> segments
    ) {
        for (int index = position - 1; index >= 0; index--) {
            if (boundary(segments.get(tokens.get(index)).excerpt())) {
                return index + 1;
            }
        }
        return 0;
    }

    private static int firstContentToken(
            List<Integer> tokens,
            List<Segment> segments
    ) {
        for (int index = 0; index < tokens.size(); index++) {
            if (!boundary(segments.get(tokens.get(index)).excerpt())) {
                return index;
            }
        }
        return 0;
    }

    private static int lastContentToken(
            List<Integer> tokens,
            List<Segment> segments
    ) {
        for (int index = tokens.size() - 1; index >= 0; index--) {
            if (!boundary(segments.get(tokens.get(index)).excerpt())) {
                return index;
            }
        }
        return tokens.size() - 1;
    }

    private static int nextBoundary(
            int position,
            List<Integer> tokens,
            List<Segment> segments
    ) {
        for (int index = position + 1; index < tokens.size(); index++) {
            if (boundary(segments.get(tokens.get(index)).excerpt())) {
                return Math.max(position, index - 1);
            }
        }
        return tokens.size() - 1;
    }

    private static boolean boundary(String excerpt) {
        return excerpt.codePoints().anyMatch(value -> switch (value) {
            case ',', '.', '!', '?', ';', ':', '\u2014', '\u2013' -> true;
            default -> false;
        });
    }

    private static int codePointClass(int codePoint) {
        if (Character.isWhitespace(codePoint)) {
            return 0;
        }
        if (Character.isLetterOrDigit(codePoint)) {
            return 1;
        }
        return 2;
    }

    record Segment(
            int startCodePoint,
            int endCodePoint,
            String excerpt,
            int characterClass
    ) {
    }

    record FieldIndex(
            int codePointLength,
            boolean complete,
            List<Segment> segments,
            List<EvidenceSpan> phraseWindows,
            boolean phraseWindowsComplete
    ) {

        FieldIndex {
            segments = List.copyOf(segments);
            phraseWindows = List.copyOf(phraseWindows);
        }
    }

    private static final class WindowCollector {

        private final SemanticContentField field;
        private final String source;
        private final Set<EvidenceSpan> windows = new LinkedHashSet<>();
        private boolean truncated;

        private WindowCollector(
                SemanticContentField field,
                String source
        ) {
            this.field = field;
            this.source = source;
        }

        void add(int startCodePoint, int endCodePoint) {
            if (endCodePoint <= startCodePoint
                    || endCodePoint - startCodePoint
                    > MAX_PHRASE_WINDOW_CODE_POINTS) {
                return;
            }
            int start = source.offsetByCodePoints(0, startCodePoint);
            int end = source.offsetByCodePoints(0, endCodePoint);
            EvidenceSpan candidate = new EvidenceSpan(
                    field,
                    startCodePoint,
                    endCodePoint,
                    source.substring(start, end)
            );
            if (windows.contains(candidate)) {
                return;
            }
            if (windows.size() == MAX_PHRASE_WINDOWS) {
                truncated = true;
                return;
            }
            windows.add(candidate);
        }

        List<EvidenceSpan> values() {
            return List.copyOf(windows);
        }

        boolean truncated() {
            return truncated;
        }
    }
}
