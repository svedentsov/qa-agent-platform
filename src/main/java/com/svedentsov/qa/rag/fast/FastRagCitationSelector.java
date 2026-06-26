package com.svedentsov.qa.rag.fast;

import com.svedentsov.qa.rag.domain.model.SourceCitation;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class FastRagCitationSelector {

    private static final Pattern IDENTIFIER_TOKEN_PATTERN = Pattern.compile("\\b[A-Za-z][A-Za-z0-9]+(?:[-_][A-Za-z0-9]+)+\\b");

    public List<SourceCitation> forDraft(List<SourceCitation> citations, String draftText) {
        if (citations == null || citations.isEmpty() || draftText == null || draftText.isBlank()) {
            return citations == null ? List.of() : citations;
        }
        String normalizedDraft = normalize(draftText);
        if (normalizedDraft.equals(normalize(FastRagNoAnswerPolicy.NO_ANSWER))) {
            return citations;
        }
        List<SourceCitation> matching = citations.stream()
                .filter(citation -> {
                    String snippet = normalize(citation.textSnippet());
                    return snippet.contains(normalizedDraft) || normalizedDraft.contains(snippet);
                })
                .toList();
        if (matching.isEmpty()) {
            List<String> identifiers = identifierTokens(draftText);
            if (!identifiers.isEmpty()) {
                matching = citations.stream()
                        .filter(citation -> {
                            String snippet = normalize(citation.textSnippet());
                            return identifiers.stream().allMatch(snippet::contains);
                        })
                        .toList();
            }
        }
        return matching.isEmpty() ? citations : matching;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private List<String> identifierTokens(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        List<String> tokens = new ArrayList<>();
        Matcher matcher = IDENTIFIER_TOKEN_PATTERN.matcher(value);
        while (matcher.find()) {
            String token = matcher.group().toLowerCase(Locale.ROOT);
            if (!tokens.contains(token)) {
                tokens.add(token);
            }
        }
        return tokens;
    }
}
