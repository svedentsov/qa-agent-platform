package com.svedentsov.qa.pushquality.domain;

import java.util.Objects;
import java.util.Optional;

/**
 * Managed profile schemas. Published v1 evidence remains immutable; new
 * drafts and publications use the explicit v2 activation contract.
 */
public final class PushEvaluationProfileSchemaCatalog {

    public static final String HISTORICAL = "push-evaluation-profile-v1";
    public static final String CURRENT = "push-evaluation-profile-v2";
    private static final Definition CURRENT_DEFINITION = new Definition(CURRENT);
    private static final Definition HISTORICAL_DEFINITION = new Definition(HISTORICAL);

    private PushEvaluationProfileSchemaCatalog() {
    }

    public static Optional<Definition> find(String schemaVersion) {
        if (schemaVersion == null) {
            return Optional.empty();
        }
        String version = schemaVersion.trim();
        if (CURRENT.equals(version)) {
            return Optional.of(CURRENT_DEFINITION);
        }
        return HISTORICAL.equals(version)
            ? Optional.of(HISTORICAL_DEFINITION)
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
            if (!CURRENT.equals(schemaVersion)
                && !HISTORICAL.equals(schemaVersion)) {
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
