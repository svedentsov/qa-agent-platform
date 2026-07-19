package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.AllowedEnvironmentContext;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.DataField;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.DataSchemaContext;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.FieldType;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.BindingSpec;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.ALLOWED_ENVIRONMENT_VERSION;
import static com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.DATA_SCHEMA_VERSION;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceJourneyTestDataContextsTest {
    private static final Instant NOW = Instant.parse("2026-07-13T10:00:00Z");
    private static final String HASH = "a".repeat(64);

    @Test
    void acceptsOnlyAnExactSyntheticSchemaAndItsAllowedEnvironment() {
        UUID projectId = UUID.randomUUID();
        DataSchemaContext schema = schema(DataSensitivity.INTERNAL, false);
        AllowedEnvironmentContext environment = new AllowedEnvironmentContext(
                ALLOWED_ENVIRONMENT_VERSION, "local-test", "ISOLATED_TEST", projectId,
                Set.of(DataSensitivity.INTERNAL.name()), HASH,
                NOW.minusSeconds(60), NOW.plusSeconds(3_600), "b".repeat(64));

        assertThat(environment.allows(schema, projectId, NOW)).isTrue();
        assertThat(environment.allows(schema, UUID.randomUUID(), NOW)).isFalse();
    }

    @Test
    void rejectsUnknownClassificationAndAHiddenSensitiveField() {
        assertThatThrownBy(() -> new DataSchemaContext(
                DATA_SCHEMA_VERSION, "schema-1", 1, HASH, HASH, HASH,
                List.of(new DataField("name", FieldType.STRING, true, false, 64)),
                "Безопасная синтетика", TestDataStrategy.SYNTHETIC,
                DataSourceClass.UNKNOWN, DataSensitivity.INTERNAL, 10, "seed-1",
                StorageClass.ENCRYPTED_TEST, MutationMode.READ_ONLY, 600,
                List.of(new BindingSpec("TC-1", "local-test", "users", HASH)), NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("J6_DATA_SCHEMA_CLASSIFICATION_UNKNOWN");

        assertThatThrownBy(() -> schema(DataSensitivity.INTERNAL, true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("J6_DATA_SCHEMA_SENSITIVITY_MISMATCH");
    }

    private DataSchemaContext schema(DataSensitivity sensitivity, boolean sensitiveField) {
        return new DataSchemaContext(
                DATA_SCHEMA_VERSION, "schema-1", 1, HASH, HASH, HASH,
                List.of(new DataField("name", FieldType.STRING, true, sensitiveField, 64)),
                "Безопасная синтетика", TestDataStrategy.SYNTHETIC,
                DataSourceClass.NONE, sensitivity, 10, "seed-1",
                StorageClass.ENCRYPTED_TEST, MutationMode.READ_ONLY, 600,
                List.of(new BindingSpec("TC-1", "local-test", "users", HASH)), NOW);
    }
}
