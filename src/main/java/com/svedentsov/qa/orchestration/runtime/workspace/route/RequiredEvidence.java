package com.svedentsov.qa.orchestration.runtime.workspace.route;

import java.util.Locale;

/**
 * Доказательство, которое должен создать конкретный шаг маршрута.
 */
public record RequiredEvidence(
    String id,
    int schemaVersion,
    String mediaType,
    String descriptionRu,
    boolean immutable
) {
    public RequiredEvidence {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Нужно указать id доказательства");
        }
        if (schemaVersion < 1) {
            throw new IllegalArgumentException("Версия схемы доказательства должна быть положительной");
        }
        id = id.trim().toLowerCase(Locale.ROOT);
        mediaType = clean(mediaType, "application/json");
        descriptionRu = clean(descriptionRu, id);
    }

    public String versionedId() {
        return id + "@" + schemaVersion;
    }

    private static String clean(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
