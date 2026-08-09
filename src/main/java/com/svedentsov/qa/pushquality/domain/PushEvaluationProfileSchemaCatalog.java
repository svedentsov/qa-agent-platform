package com.svedentsov.qa.pushquality.domain;

import java.util.Objects;
import java.util.Optional;

/** Single profile schema used by the configurable evaluator runtime. */
public final class PushEvaluationProfileSchemaCatalog {

    public static final String CURRENT = "push-evaluation-profile-v1";
    private static final Definition DEFINITION = new Definition(CURRENT);

    private PushEvaluationProfileSchemaCatalog() {
    }

    public static Optional<Definition> find(String schemaVersion) {
        if (schemaVersion == null) {
            return Optional.empty();
        }
        return CURRENT.equals(schemaVersion.trim())
                ? Optional.of(DEFINITION)
                : Optional.empty();
    }

    public static Definition require(String schemaVersion) {
        return find(schemaVersion).orElseThrow(() ->
                new IllegalArgumentException(
                        "Unsupported profile schema version"
                ));
    }

    public static boolean managed(String schemaVersion) {
        return find(schemaVersion).isPresent();
    }

    public record Definition(String schemaVersion) {

        public Definition {
            schemaVersion = Objects.requireNonNull(
                    schemaVersion,
                    "schemaVersion"
            );
            if (!CURRENT.equals(schemaVersion)) {
                throw new IllegalArgumentException(
                        "Unsupported profile schema version"
                );
            }
        }

        public boolean managed() {
            return true;
        }
    }
}
