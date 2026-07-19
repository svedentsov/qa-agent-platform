package com.svedentsov.qa.assistant.contract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Stable skill snapshot that can cross feature boundaries. */
public record AssistantSkillInvocation(
        String id,
        String name,
        String description,
        String skillMd,
        String sourceUrl,
        String version,
        String versionId,
        String contentHash,
        String validationStatus,
        String sourceType,
        List<AssistantSkillFile> files
) {
    public AssistantSkillInvocation {
        files = immutableNullableList(files);
    }

    public AssistantSkillInvocation(
            String id,
            String name,
            String description,
            String skillMd,
            String sourceUrl,
            String version
    ) {
        this(id, name, description, skillMd, sourceUrl, version, null, null, null, null, List.of());
    }

    public List<AssistantSkillFile> filesOrEmpty() {
        return files == null ? List.of() : files;
    }

    private static <T> List<T> immutableNullableList(List<T> values) {
        return values == null ? null : Collections.unmodifiableList(new ArrayList<>(values));
    }
}
