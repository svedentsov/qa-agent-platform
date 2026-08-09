package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushQualityFailure
        .FailureKind;

import java.util.Objects;

import static com.svedentsov.qa.pushquality.domain
        .PushProfileBuilderContracts.FORM_SCHEMA_VERSION;

/** Prevents the frozen v1 mapper from reading a newer persisted form. */
public final class PushProfileV1DraftSchemaBoundary {

    private PushProfileV1DraftSchemaBoundary() {
    }

    public static SchemaDecision classify(String formSchemaVersion) {
        String version = Objects.requireNonNull(
                formSchemaVersion,
                "formSchemaVersion"
        );
        return FORM_SCHEMA_VERSION.equals(version)
                ? SchemaDecision.V1_SUPPORTED
                : SchemaDecision.UPGRADE_REQUIRED;
    }

    public static void requireV1(String formSchemaVersion) {
        if (classify(formSchemaVersion)
                == SchemaDecision.UPGRADE_REQUIRED) {
            throw new PushQualityFailure(
                    FailureKind.CONFLICT,
                    "UPGRADE_REQUIRED"
            );
        }
    }

    public enum SchemaDecision {
        V1_SUPPORTED,
        UPGRADE_REQUIRED
    }
}
