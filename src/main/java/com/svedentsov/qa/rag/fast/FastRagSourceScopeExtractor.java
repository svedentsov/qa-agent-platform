package com.svedentsov.qa.rag.fast;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class FastRagSourceScopeExtractor {

    private static final Pattern QUOTED_SOURCE_PATTERN = Pattern.compile(
        "(?iuU)\\b(?:source|document|page|источник(?:е|а|и|ом)?|документ(?:е|а|ом)?|страниц(?:е|а|ы|у)?)\\s*[:=-]?\\s*[\"«“]([^\"»”]{3,160})[\"»”]"
    );
    private static final Pattern FILE_NAME_PATTERN = Pattern.compile(
        "(?iuU)(?<![\\p{L}\\p{N}_.-])([\\p{L}\\p{N}][\\p{L}\\p{N}_.-]{1,158}\\.(?:txt|md|markdown|csv|tsv|json|ya?ml|xml|log|pdf|docx?|xlsx?|pptx?))(?![\\p{L}\\p{N}_-])"
    );

    private FastRagSourceScopeExtractor() {
    }

    public static List<String> sourceNames(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        Set<String> sourceNames = new LinkedHashSet<>();
        Matcher matcher = QUOTED_SOURCE_PATTERN.matcher(query);
        while (matcher.find()) {
            String sourceName = matcher.group(1);
            if (sourceName != null && !sourceName.isBlank()) {
                sourceNames.add(sourceName.trim());
            }
        }
        matcher = FILE_NAME_PATTERN.matcher(query);
        while (matcher.find()) {
            String sourceName = matcher.group(1);
            if (sourceName != null && !sourceName.isBlank()) {
                sourceNames.add(sourceName.trim());
            }
        }
        return List.copyOf(sourceNames);
    }

    public static boolean isStandaloneSourceName(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        List<String> names = sourceNames(query);
        if (names.size() != 1) {
            return false;
        }
        String normalized = query.trim();
        String sourceName = names.getFirst();
        return normalized.equalsIgnoreCase(sourceName)
            || normalized.equalsIgnoreCase("\"" + sourceName + "\"")
            || normalized.equalsIgnoreCase("«" + sourceName + "»")
            || normalized.equalsIgnoreCase("`" + sourceName + "`");
    }
}
