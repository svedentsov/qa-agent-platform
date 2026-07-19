package com.svedentsov.qa.orchestration.runtime.source;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class SourceRegistryMigrationContractTest {

    private static final String MIGRATION = "/db/migration/V321__Create_agent_source_registry.sql";
    private static final String MANIFEST = "/contracts/agent-runtime-v2-contract.json";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void migrationCreatesLogicalSourcesImmutableVersionsAndBranchBindings() {
        String sql = resource(MIGRATION);

        assertThat(sql).contains(
                "CREATE TABLE IF NOT EXISTS agent_sources",
                "CREATE TABLE IF NOT EXISTS agent_source_versions",
                "CREATE TABLE IF NOT EXISTS agent_session_artifact_bindings",
                "FOREIGN KEY (source_id, current_version_id)",
                "FOREIGN KEY (source_id, version_id)",
                "REFERENCES agent_source_versions(source_id, version_id)",
                "session_id UUID NOT NULL REFERENCES chat_sessions(session_id)",
                "branch_id UUID NOT NULL",
                "turn_id UUID NOT NULL"
        );
        assertThat(sql).contains(
                "owner_id VARCHAR(255) NOT NULL",
                "tenant_id VARCHAR(120)",
                "project_id UUID",
                "space_id UUID",
                "access_scope VARCHAR(20) NOT NULL",
                "enforce_agent_session_binding_scope_snapshot",
                "FOR SHARE",
                "trg_agent_session_binding_scope_snapshot",
                "ACL columns are an audit snapshot, never an authorization authority",
                "Runtime resolution must always re-authorize against the current agent_sources scope"
        );
        for (SourceAccessScope scope : SourceAccessScope.values()) {
            assertThat(sql).contains("'" + scope.name() + "'");
        }
        for (SourceBindingType type : SourceBindingType.values()) {
            assertThat(sql).contains("'" + type.name() + "'");
        }
        for (SourceBindingActor actor : SourceBindingActor.values()) {
            assertThat(sql).contains("'" + actor.name() + "'");
        }
    }

    @Test
    void migrationPinsActualSha256AndProtectsVersionIdentity() {
        String sql = resource(MIGRATION);

        assertThat(sql).contains(
                "content_hash VARCHAR(64) NOT NULL",
                "content_hash_algorithm VARCHAR(16) NOT NULL DEFAULT 'SHA-256'",
                "content_hash ~ '^[0-9a-f]{64}$'",
                "storage_uri ~ '^[A-Za-z][A-Za-z0-9+.-]*://[^[:space:]]+$'",
                "reject_agent_source_version_identity_mutation",
                "trg_agent_source_version_identity_immutable",
                "enforce_agent_source_version_status_transition"
        );
        assertThat(sql).contains("SHA-256 is computed from actual raw bytes before persistence");
        assertThat(sql).doesNotContain("file_path");
    }

    @Test
    void lifecycleFailureAndBindingEnumsMatchMachineContract() {
        String sql = resource(MIGRATION);
        JsonNode contract = manifest();

        Set<String> manifestStatuses = textSet(contract.path("statusContracts").path("source").path("values"));
        assertThat(manifestStatuses)
                .containsExactlyInAnyOrderElementsOf(enumNames(SourceLifecycleStatus.values()));
        manifestStatuses.forEach(status -> assertThat(sql).contains("'" + status + "'"));

        Set<String> manifestFailureCodes = new LinkedHashSet<>();
        contract.path("failureCodes").path("source")
                .forEach(entry -> manifestFailureCodes.add(entry.path("code").asText()));
        assertThat(manifestFailureCodes)
                .containsExactlyInAnyOrderElementsOf(enumNames(SourceFailureCode.values()));
        manifestFailureCodes.forEach(code -> assertThat(sql).contains("'" + code + "'"));

        JsonNode bindingFields = contract.path("schemas").path("SessionArtifactBinding").path("fields");
        assertThat(textSet(bindingFields.path("bindingType").path("values")))
                .containsExactlyInAnyOrderElementsOf(enumNames(SourceBindingType.values()));
        assertThat(textSet(bindingFields.path("boundBy").path("values")))
                .containsExactlyInAnyOrderElementsOf(enumNames(SourceBindingActor.values()));
    }

    @Test
    void publicHandleExactlyMatchesSafeManifestAndInternalFieldsStaySeparate() {
        JsonNode schemas = manifest().path("schemas");
        Set<String> publicFields = fieldNames(schemas.path("SourceHandle").path("fields"));
        Set<String> internalFields = fieldNames(schemas.path("InternalSourceRecord").path("fields"));
        Set<String> recordFields = new LinkedHashSet<>();
        Arrays.stream(SourceHandle.class.getRecordComponents())
                .map(RecordComponent::getName)
                .forEach(recordFields::add);

        assertThat(recordFields).containsExactlyInAnyOrderElementsOf(publicFields);
        assertThat(publicFields).doesNotContain(
                "ownerId",
                "tenantId",
                "projectId",
                "spaceId",
                "storageUri",
                "filePath"
        );
        assertThat(internalFields).contains(
                "ownerId",
                "tenantId",
                "projectId",
                "spaceId",
                "storageUri"
        );
    }

    private JsonNode manifest() {
        try {
            return objectMapper.readTree(resource(MANIFEST));
        } catch (IOException error) {
            throw new IllegalStateException("Could not parse source registry contract", error);
        }
    }

    private Set<String> textSet(JsonNode array) {
        assertThat(array.isArray()).isTrue();
        Set<String> values = new LinkedHashSet<>();
        array.forEach(value -> assertThat(values.add(value.asText())).isTrue());
        return values;
    }

    private Set<String> fieldNames(JsonNode object) {
        assertThat(object.isObject()).isTrue();
        Set<String> fields = new LinkedHashSet<>();
        object.fieldNames().forEachRemaining(fields::add);
        return fields;
    }

    private <E extends Enum<E>> Set<String> enumNames(E[] values) {
        Set<String> names = new LinkedHashSet<>();
        Arrays.stream(values).map(Enum::name).forEach(names::add);
        return names;
    }

    private String resource(String path) {
        try (InputStream stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).as("resource %s", path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read " + path, error);
        }
    }
}
