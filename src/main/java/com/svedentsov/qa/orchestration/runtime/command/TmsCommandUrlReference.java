package com.svedentsov.qa.orchestration.runtime.command;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TmsCommandUrlReference {

    private final Pattern projectId;
    private final Pattern anyReference;
    private final Pattern projectReference;

    TmsCommandUrlReference(String uuidRegex) {
        projectId = Pattern.compile(
                "(?i)(?:/api/v1/tms/projects|/tms/projects)/(" + uuidRegex + ")(?:[/?#]|$)"
        );
        anyReference = Pattern.compile("(?i)(?:https?://\\S+|(?:/api/v1/tms|/tms)/\\S+)");
        projectReference = Pattern.compile(
                "(?i)(?:https?://[^\\s/]+)?(?:/api/v1/tms/projects|/tms/projects)/"
                        + uuidRegex + "\\S*"
        );
    }

    Optional<String> projectId(String rawText) {
        if (!MultilingualCommandText.hasText(rawText)) {
            return Optional.empty();
        }
        Matcher matcher = projectId.matcher(rawText);
        return matcher.find() ? Optional.ofNullable(matcher.group(1)) : Optional.empty();
    }

    String withoutAnyReference(String rawText) {
        if (!MultilingualCommandText.hasText(rawText)) {
            return "";
        }
        return cleanWithout(rawText, anyReference);
    }

    String withoutProjectReference(String rawText) {
        if (!MultilingualCommandText.hasText(rawText)) {
            return "";
        }
        return cleanWithout(rawText, projectReference);
    }

    private String cleanWithout(String rawText, Pattern pattern) {
        return MultilingualCommandText.clean(pattern.matcher(rawText).replaceAll(" "));
    }
}
