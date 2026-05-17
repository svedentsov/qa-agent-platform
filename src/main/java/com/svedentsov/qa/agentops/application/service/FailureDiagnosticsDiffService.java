package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.FailureDiagnosticsResponse;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

@Service
public class FailureDiagnosticsDiffService {

    private static final Pattern SENTENCE_BOUNDARY = Pattern.compile("(?<=[.!?])\\s+|\\R+");
    private static final Pattern SPACE = Pattern.compile("\\s+");

    public FailureDiagnosticsResponse.DiffDto buildDiff(String expected, String actual) {
        String expectedText = normalizeText(expected);
        String actualText = normalizeText(actual);
        List<String> expectedParts = split(expectedText);
        List<String> actualParts = split(actualText);
        int[][] lcs = lcs(expectedParts, actualParts);
        List<FailureDiagnosticsResponse.DiffChunkDto> chunks = new ArrayList<>();
        buildChunks(expectedParts, actualParts, lcs, 0, 0, chunks);
        if (chunks.isEmpty() && (!expectedText.isBlank() || !actualText.isBlank())) {
            chunks.add(FailureDiagnosticsResponse.DiffChunkDto.builder()
                    .type(expectedText.equals(actualText) ? "equal" : "changed")
                    .text(expectedText.equals(actualText) ? expectedText : actualText)
                    .oldStart(1)
                    .oldLines(expectedText.isBlank() ? 0 : 1)
                    .newStart(1)
                    .newLines(actualText.isBlank() ? 0 : 1)
                    .build());
        }
        return FailureDiagnosticsResponse.DiffDto.builder()
                .chunks(chunks)
                .expectedText(expectedText)
                .actualText(actualText)
                .mode("sentence_lcs")
                .build();
    }

    private void buildChunks(
            List<String> expected,
            List<String> actual,
            int[][] lcs,
            int oldIndex,
            int newIndex,
            List<FailureDiagnosticsResponse.DiffChunkDto> chunks
    ) {
        int i = oldIndex;
        int j = newIndex;
        while (i < expected.size() && j < actual.size()) {
            if (expected.get(i).equalsIgnoreCase(actual.get(j))) {
                addChunk(chunks, "equal", expected.get(i), i + 1, 1, j + 1, 1);
                i++;
                j++;
            } else if (lcs[i + 1][j] >= lcs[i][j + 1]) {
                addChunk(chunks, "added", expected.get(i), i + 1, 1, j + 1, 0);
                i++;
            } else {
                addChunk(chunks, "removed", actual.get(j), i + 1, 0, j + 1, 1);
                j++;
            }
        }
        while (i < expected.size()) {
            addChunk(chunks, "added", expected.get(i), i + 1, 1, j + 1, 0);
            i++;
        }
        while (j < actual.size()) {
            addChunk(chunks, "removed", actual.get(j), i + 1, 0, j + 1, 1);
            j++;
        }
    }

    private void addChunk(
            List<FailureDiagnosticsResponse.DiffChunkDto> chunks,
            String type,
            String text,
            int oldStart,
            int oldLines,
            int newStart,
            int newLines
    ) {
        if (text == null || text.isBlank()) {
            return;
        }
        chunks.add(FailureDiagnosticsResponse.DiffChunkDto.builder()
                .type(type)
                .text(text)
                .oldStart(oldStart)
                .oldLines(oldLines)
                .newStart(newStart)
                .newLines(newLines)
                .build());
    }

    private int[][] lcs(List<String> expected, List<String> actual) {
        int[][] result = new int[expected.size() + 1][actual.size() + 1];
        for (int i = expected.size() - 1; i >= 0; i--) {
            for (int j = actual.size() - 1; j >= 0; j--) {
                if (expected.get(i).equalsIgnoreCase(actual.get(j))) {
                    result[i][j] = result[i + 1][j + 1] + 1;
                } else {
                    result[i][j] = Math.max(result[i + 1][j], result[i][j + 1]);
                }
            }
        }
        return result;
    }

    private List<String> split(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        String[] parts = SENTENCE_BOUNDARY.split(value);
        List<String> result = new ArrayList<>();
        for (String part : parts) {
            String normalized = normalizeText(part);
            if (!normalized.isBlank()) {
                result.add(normalized);
            }
        }
        return result;
    }

    private String normalizeText(String value) {
        if (value == null) {
            return "";
        }
        return SPACE.matcher(value.trim()).replaceAll(" ");
    }
}
