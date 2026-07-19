package com.svedentsov.qa.orchestration.runtime.workspace.testdata.local;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.DataField;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.DataSchemaContext;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.FieldType;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.AllowedEnvironmentContext;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.PrivacyPolicyContext;
import com.svedentsov.qa.orchestration.runtime.workspace.testdata.local.J6LocalTestDataControl.VerifiedSpecification;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataFailureCode;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataJourneyException;
import io.r2dbc.spi.R2dbcException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.ReactiveTransactionManager;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.DATA_SCHEMA_VERSION;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LocalJ6TestDataGatewayBoundaryTest {

    private static final String HASH = "a".repeat(64);
    private static final Instant NOW = Instant.parse("2026-07-14T10:00:00Z");

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private PostgresLocalJ6TestDataGateway gateway;

    @BeforeEach
    void setUp() {
        gateway = new PostgresLocalJ6TestDataGateway(
                mock(DatabaseClient.class),
                mock(ReactiveTransactionManager.class),
                mapper,
                new LocalJ6TestDataProperties(
                        true, "test-only-external-j6-key-0123456789", 1, "j6-local-v1", 10_000,
                        Duration.ofDays(7), Duration.ofHours(6), "j6-local-isolated", "Local J6 store")
        );
    }

    @Test
    void syntheticPayloadCoversEveryFieldTypeSensitiveStringAndDeterministicRows() {
        UUID datasetId = UUID.randomUUID();
        DataSchemaContext schema = schema();

        ObjectNode payload = invoke("syntheticPayload",
                new Class<?>[]{UUID.class, DataSchemaContext.class}, datasetId, schema);

        assertThat(payload.path("rows")).hasSize(2);
        JsonNode first = payload.path("rows").get(0);
        JsonNode second = payload.path("rows").get(1);
        assertThat(first.path("email").asText()).startsWith("synthetic-").endsWith("@example.test");
        assertThat(first.path("label").asText()).startsWith("sample-label-");
        assertThat(first.path("count").asLong()).isEqualTo(1);
        assertThat(first.path("amount").isNumber()).isTrue();
        assertThat(first.path("enabled").asBoolean()).isTrue();
        assertThat(second.path("enabled").asBoolean()).isFalse();
        assertThat(first.path("day").asText()).isEqualTo("2020-01-01");
        assertThat(first.path("moment").asText()).isEqualTo("2020-01-01T00:00:00Z");
        assertThat(UUID.fromString(first.path("identifier").asText())).isNotNull();

        invoke("validatePayload", new Class<?>[]{JsonNode.class, UUID.class, DataSchemaContext.class},
                payload, datasetId, schema);
        ObjectNode same = invoke("syntheticPayload",
                new Class<?>[]{UUID.class, DataSchemaContext.class}, datasetId, schema);
        assertThat(same).isEqualTo(payload);
    }

    @Test
    void payloadValidationRejectsEveryEnvelopeRowShapeTypeAndSensitiveValueFamily() {
        UUID datasetId = UUID.randomUUID();
        DataSchemaContext schema = schema();
        ObjectNode valid = invoke("syntheticPayload",
                new Class<?>[]{UUID.class, DataSchemaContext.class}, datasetId, schema);

        assertValidationFailure(null, datasetId, schema, "ENVELOPE");
        assertValidationFailure(mapper.getNodeFactory().textNode("bad"), datasetId, schema, "ENVELOPE");
        ObjectNode extra = valid.deepCopy();
        extra.put("extra", true);
        assertValidationFailure(extra, datasetId, schema, "ENVELOPE");
        ObjectNode wrongVersion = valid.deepCopy();
        wrongVersion.put("schemaVersion", "bad");
        assertValidationFailure(wrongVersion, datasetId, schema, "ENVELOPE");
        ObjectNode wrongDataset = valid.deepCopy();
        wrongDataset.put("datasetId", UUID.randomUUID().toString());
        assertValidationFailure(wrongDataset, datasetId, schema, "ENVELOPE");
        ObjectNode wrongHash = valid.deepCopy();
        wrongHash.put("schemaHash", "b".repeat(64));
        assertValidationFailure(wrongHash, datasetId, schema, "ENVELOPE");
        ObjectNode wrongRows = valid.deepCopy();
        wrongRows.put("rows", "bad");
        assertValidationFailure(wrongRows, datasetId, schema, "ENVELOPE");
        ObjectNode wrongCount = valid.deepCopy();
        ((com.fasterxml.jackson.databind.node.ArrayNode) wrongCount.path("rows")).remove(0);
        assertValidationFailure(wrongCount, datasetId, schema, "ENVELOPE");

        ObjectNode scalarRow = valid.deepCopy();
        ((com.fasterxml.jackson.databind.node.ArrayNode) scalarRow.path("rows")).set(0,
                mapper.getNodeFactory().textNode("bad"));
        assertValidationFailure(scalarRow, datasetId, schema, "ROW_SHAPE");
        ObjectNode missingField = valid.deepCopy();
        ((ObjectNode) missingField.path("rows").get(0)).remove("label");
        assertValidationFailure(missingField, datasetId, schema, "ROW_SHAPE");
        ObjectNode wrongType = valid.deepCopy();
        ((ObjectNode) wrongType.path("rows").get(0)).put("count", "bad");
        assertValidationFailure(wrongType, datasetId, schema, "FIELD_VALUE");
        ObjectNode rawSensitive = valid.deepCopy();
        ((ObjectNode) rawSensitive.path("rows").get(0)).put("email", "person@example.com");
        assertValidationFailure(rawSensitive, datasetId, schema, "FIELD_VALUE");
    }

    @Test
    void typeDateInstantUuidJsonAndScalarHelpersCoverValidInvalidAndFailureBranches() throws Exception {
        Map<FieldType, JsonNode> valid = Map.of(
                FieldType.STRING, mapper.getNodeFactory().textNode("x"),
                FieldType.INTEGER, mapper.getNodeFactory().numberNode(1),
                FieldType.DECIMAL, mapper.getNodeFactory().numberNode(1.5),
                FieldType.BOOLEAN, mapper.getNodeFactory().booleanNode(true),
                FieldType.DATE, mapper.getNodeFactory().textNode("2026-07-14"),
                FieldType.TIMESTAMP, mapper.getNodeFactory().textNode("2026-07-14T10:00:00Z"),
                FieldType.UUID, mapper.getNodeFactory().textNode(UUID.randomUUID().toString())
        );
        for (Map.Entry<FieldType, JsonNode> entry : valid.entrySet()) {
            assertThat(validType(entry.getValue(), new DataField(
                    "field", entry.getKey(), true, false, entry.getKey() == FieldType.STRING ? 8 : 0))).isTrue();
        }
        assertThat(validType(mapper.getNodeFactory().textNode(""),
                new DataField("field", FieldType.STRING, true, false, 8))).isFalse();
        assertThat(validType(mapper.getNodeFactory().textNode("too-long-value"),
                new DataField("field", FieldType.STRING, true, false, 8))).isFalse();
        assertThat(validType(mapper.getNodeFactory().textNode("1"),
                new DataField("field", FieldType.INTEGER, true, false, 0))).isFalse();
        assertThat(validType(mapper.getNodeFactory().textNode("bad"),
                new DataField("field", FieldType.DATE, true, false, 0))).isFalse();
        assertThat(validType(mapper.getNodeFactory().textNode("bad"),
                new DataField("field", FieldType.TIMESTAMP, true, false, 0))).isFalse();
        assertThat(validType(mapper.getNodeFactory().textNode("bad"),
                new DataField("field", FieldType.UUID, true, false, 0))).isFalse();

        assertThat(bool("parseDate", new Class<?>[]{String.class}, "2026-07-14")).isTrue();
        assertThat(bool("parseDate", new Class<?>[]{String.class}, "bad")).isFalse();
        assertThat(bool("parseInstant", new Class<?>[]{String.class}, "2026-07-14T10:00:00Z")).isTrue();
        assertThat(bool("parseInstant", new Class<?>[]{String.class}, "bad")).isFalse();
        assertThat(bool("parseUuid", new Class<?>[]{String.class}, UUID.randomUUID().toString())).isTrue();
        assertThat(bool("parseUuid", new Class<?>[]{String.class}, "bad")).isFalse();
        assertThat((Long) invoke("number", new Class<?>[]{Object.class}, 3)).isEqualTo(3L);
        assertThatThrownBy(() -> invoke("number", new Class<?>[]{Object.class}, "bad"))
                .isInstanceOf(TestDataJourneyException.class);

        assertThat((String) invoke("json", new Class<?>[]{Object.class}, Map.of("a", 1)))
                .isEqualTo("{\"a\":1}");
        assertThatThrownBy(() -> invoke("json", new Class<?>[]{Object.class}, (Object) null))
                .isInstanceOf(TestDataJourneyException.class);
        assertThat((JsonNode) invoke("readTree", new Class<?>[]{String.class, String.class}, "{\"a\":1}", "CODE"))
                .isEqualTo(mapper.readTree("{\"a\":1}"));
        assertThatThrownBy(() -> invoke("readTree", new Class<?>[]{String.class, String.class}, "{", "CODE"))
                .isInstanceOf(TestDataJourneyException.class);
        assertThat(this.<Map<String, Object>>invoke("decode",
                new Class<?>[]{String.class, Class.class, String.class}, "{\"a\":1}", Map.class, "CODE"))
                .containsEntry("a", 1);
        assertThatThrownBy(() -> invoke("decode",
                new Class<?>[]{String.class, Class.class, String.class}, "{\"unknown\":1}", DataField.class, "CODE"))
                .isInstanceOf(TestDataJourneyException.class);

        assertThat(this.<Set<String>>invoke("fields", new Class<?>[]{JsonNode.class}, mapper.readTree("{\"a\":1,\"b\":2}")))
                .containsExactlyInAnyOrder("a", "b");
        UUID stable = invoke("stableUuid", new Class<?>[]{Object[].class}, (Object) new Object[]{"a", null, 1});
        assertThat((UUID) invoke("stableUuid", new Class<?>[]{Object[].class},
                (Object) new Object[]{"a", null, 1})).isEqualTo(stable);
        assertThat((Instant) invoke("minimum", new Class<?>[]{Instant.class, Instant.class}, NOW, NOW.plusSeconds(1)))
                .isEqualTo(NOW);
        assertThat((Instant) invoke("minimum", new Class<?>[]{Instant.class, Instant.class}, NOW.plusSeconds(1), NOW))
                .isEqualTo(NOW);
    }

    @Test
    void claimReceiptTimeErrorSanitizingAndDatabaseMappingCoverEveryClaimAndSqlState() {
        UUID dataset = UUID.randomUUID();
        UUID plan = UUID.randomUUID();
        Scope scope = scope();
        MaterializationClaim materialization = new MaterializationClaim(
                dataset, plan, scope, TestDataStrategy.SYNTHETIC, HASH, HASH, HASH, HASH, HASH,
                1, "seed", "", HASH, "producer", NOW, HASH);
        ValidationClaim validation = new ValidationClaim(
                dataset, HASH, HASH, HASH, 1, CheckStatus.PASSED, CheckStatus.PASSED, CheckStatus.PASSED,
                CheckStatus.PASSED, CheckStatus.PASSED, CheckStatus.PASSED, 0, 0, 1, 1.0,
                "validator", HASH, NOW.plusSeconds(1), HASH);
        StorageClaim storage = new StorageClaim(
                dataset, HASH, HASH, StorageClass.ENCRYPTED_TEST, HASH, CheckStatus.PASSED, CheckStatus.PASSED,
                "retention-job", NOW.plusSeconds(3600), NOW.plusSeconds(2), HASH);
        BindingClaim binding = new BindingClaim(
                UUID.randomUUID(), dataset, HASH, HASH, 1, CheckStatus.PASSED, "binder", NOW.plusSeconds(3), HASH);
        IssuanceClaim issuance = new IssuanceClaim(
                UUID.randomUUID(), dataset, binding.bindingReceiptId(), HASH, HASH, HASH, CheckStatus.PASSED,
                NOW.plusSeconds(4), NOW.plusSeconds(3600), HASH);
        CleanupClaim cleanup = new CleanupClaim(
                UUID.randomUUID(), dataset, HASH, HASH, HASH, CleanupStatus.DELETED, CheckStatus.PASSED,
                1, "cleaner", NOW.plusSeconds(5), HASH);

        for (Object claim : List.of(materialization, validation, storage, binding, issuance, cleanup)) {
            assertThat((String) invoke("claimReceipt", new Class<?>[]{Object.class}, claim)).isEqualTo(HASH);
            assertThat((Instant) invoke("claimTime", new Class<?>[]{Object.class}, claim)).isNotNull();
        }
        assertThatThrownBy(() -> invoke("claimReceipt", new Class<?>[]{Object.class}, "bad"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> invoke("claimTime", new Class<?>[]{Object.class}, "bad"))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat((String) invoke("sanitizeError", new Class<?>[]{Throwable.class},
                new RuntimeException(new TestDataJourneyException(TestDataFailureCode.VALIDATION_FAILED, "secret"))))
                .isEqualTo("VALIDATION_FAILED");
        assertThat((String) invoke("sanitizeError", new Class<?>[]{Throwable.class},
                new RuntimeException(new IllegalArgumentException("secret")))).isEqualTo("IllegalArgumentException");

        TestDataJourneyException journey = new TestDataJourneyException(TestDataFailureCode.CLEANUP_FAILED, "x");
        assertThat((Throwable) invoke("mapDatabaseFailure", new Class<?>[]{Throwable.class}, journey)).isSameAs(journey);
        RuntimeException plain = new RuntimeException("plain");
        assertThat((Throwable) invoke("mapDatabaseFailure", new Class<?>[]{Throwable.class}, plain)).isSameAs(plain);
        Map<String, TestDataFailureCode> states = Map.of(
                "23505", TestDataFailureCode.IDEMPOTENCY_CONFLICT,
                "42501", TestDataFailureCode.APPROVAL_SCOPE_MISMATCH,
                "23514", TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED,
                "22023", TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED,
                "08006", TestDataFailureCode.STORAGE_UNAVAILABLE
        );
        for (Map.Entry<String, TestDataFailureCode> entry : states.entrySet()) {
            R2dbcException database = databaseError(entry.getKey());
            Throwable mapped = invoke("mapDatabaseFailure", new Class<?>[]{Throwable.class},
                    new RuntimeException(database));
            assertThat(mapped).isInstanceOfSatisfying(TestDataJourneyException.class,
                    error -> assertThat(error.code()).isEqualTo(entry.getValue()));
            assertThat((R2dbcException) invoke("databaseCause", new Class<?>[]{Throwable.class},
                    new RuntimeException(database))).isSameAs(database);
        }
        assertThat((R2dbcException) invoke("databaseCause", new Class<?>[]{Throwable.class}, plain)).isNull();
    }

    @Test
    void constructorAndRequiredTextRejectMissingDependenciesBlankAndOversizedValues() {
        LocalJ6TestDataProperties properties = new LocalJ6TestDataProperties(
                true, "test-only-external-j6-key-0123456789", null, null, null,
                null, null, null, null);
        assertThat(properties.maximumRows()).isEqualTo(10_000);
        assertThatThrownBy(() -> new PostgresLocalJ6TestDataGateway(
                null, mock(ReactiveTransactionManager.class), null, properties)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new PostgresLocalJ6TestDataGateway(
                mock(DatabaseClient.class), null, null, properties)).isInstanceOf(NullPointerException.class);
        assertThat((String) invokeStatic("required", new Class<?>[]{String.class, String.class, int.class},
                " value ", "field", 10)).isEqualTo("value");
        assertThatThrownBy(() -> invokeStatic("required",
                new Class<?>[]{String.class, String.class, int.class}, " ", "field", 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> invokeStatic("required",
                new Class<?>[]{String.class, String.class, int.class}, "too-long", "field", 3))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void verifiedSpecificationRejectsEveryUnsupportedSourceEnvironmentAndPolicyBoundary() {
        SpecificationFixture valid = specification();
        invoke("requireSupportedSpecification",
            new Class<?>[]{VerifiedSpecification.class}, valid.specification());

        SpecificationFixture generated = specification();
        when(generated.schema().sourceClass()).thenReturn(DataSourceClass.GENERATED);
        invoke("requireSupportedSpecification",
            new Class<?>[]{VerifiedSpecification.class}, generated.specification());

        assertSpecificationRejected(changed ->
            when(changed.schema().strategy()).thenReturn(TestDataStrategy.MASKED));
        assertSpecificationRejected(changed ->
            when(changed.schema().sourceClass()).thenReturn(DataSourceClass.PRODUCTION_REAL));
        assertSpecificationRejected(changed ->
            when(changed.schema().mutationMode()).thenReturn(MutationMode.UPDATE_SOURCE));
        assertSpecificationRejected(changed ->
            when(changed.schema().requestedRows()).thenReturn(10_001L));
        assertSpecificationRejected(changed ->
            when(changed.environment().allows(
                changed.schema(), changed.scope().projectId(), NOW)).thenReturn(false));
        assertSpecificationRejected(changed ->
            when(changed.policy().allowedStrategies()).thenReturn(List.of(TestDataStrategy.MASKED)));
        assertSpecificationRejected(changed ->
            when(changed.policy().allowedSources()).thenReturn(List.of(DataSourceClass.GENERATED)));
        assertSpecificationRejected(changed ->
            when(changed.policy().allowedSensitivities()).thenReturn(List.of(DataSensitivity.PUBLIC)));
        assertSpecificationRejected(changed ->
            when(changed.policy().allowedStorageClasses()).thenReturn(List.of(StorageClass.EPHEMERAL_TEST)));
        assertSpecificationRejected(changed ->
            when(changed.policy().maxRows()).thenReturn(1L));
        assertSpecificationRejected(changed ->
            when(changed.policy().maxRetentionSeconds()).thenReturn(1L));
        assertSpecificationRejected(changed ->
            when(changed.policy().validFrom()).thenReturn(NOW.plusSeconds(1)));
        assertSpecificationRejected(changed ->
            when(changed.policy().expiresAt()).thenReturn(NOW));
    }

    private DataSchemaContext schema() {
        List<DataField> fields = List.of(
                new DataField("email", FieldType.STRING, true, true, 80),
                new DataField("label", FieldType.STRING, true, false, 80),
                new DataField("count", FieldType.INTEGER, true, false, 0),
                new DataField("amount", FieldType.DECIMAL, true, false, 0),
                new DataField("enabled", FieldType.BOOLEAN, true, false, 0),
                new DataField("day", FieldType.DATE, true, false, 0),
                new DataField("moment", FieldType.TIMESTAMP, true, false, 0),
                new DataField("identifier", FieldType.UUID, true, false, 0)
        );
        return new DataSchemaContext(
                DATA_SCHEMA_VERSION, "boundary-schema", 1, HASH, HASH, "0".repeat(64), fields,
                "Boundary coverage", TestDataStrategy.SYNTHETIC, DataSourceClass.NONE,
                DataSensitivity.PERSONAL, 2, "seed-boundary", StorageClass.ENCRYPTED_TEST,
                MutationMode.CREATE_ISOLATED, 3600,
                List.of(new BindingSpec("TC-1", "j6-local-isolated", "dataset", HASH)), NOW);
    }

    private Scope scope() {
        return new Scope(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "tenant",
                UUID.randomUUID(), UUID.randomUUID());
    }

    private SpecificationFixture specification() {
        Scope scope = mock(Scope.class);
        UUID projectId = UUID.randomUUID();
        when(scope.projectId()).thenReturn(projectId);
        DataSchemaContext schema = mock(DataSchemaContext.class);
        when(schema.strategy()).thenReturn(TestDataStrategy.SYNTHETIC);
        when(schema.sourceClass()).thenReturn(DataSourceClass.NONE);
        when(schema.mutationMode()).thenReturn(MutationMode.CREATE_ISOLATED);
        when(schema.requestedRows()).thenReturn(100L);
        when(schema.sensitivity()).thenReturn(DataSensitivity.PERSONAL);
        when(schema.storageClass()).thenReturn(StorageClass.ENCRYPTED_TEST);
        when(schema.retentionSeconds()).thenReturn(3_600L);
        PrivacyPolicyClaim policy = mock(PrivacyPolicyClaim.class);
        when(policy.allowedStrategies()).thenReturn(List.of(TestDataStrategy.SYNTHETIC));
        when(policy.allowedSources()).thenReturn(List.of(DataSourceClass.NONE, DataSourceClass.GENERATED));
        when(policy.allowedSensitivities()).thenReturn(List.of(DataSensitivity.PERSONAL));
        when(policy.allowedStorageClasses()).thenReturn(List.of(StorageClass.ENCRYPTED_TEST));
        when(policy.maxRows()).thenReturn(10_000L);
        when(policy.maxRetentionSeconds()).thenReturn(86_400L);
        when(policy.validFrom()).thenReturn(NOW.minusSeconds(1));
        when(policy.expiresAt()).thenReturn(NOW.plusSeconds(86_400));
        PrivacyPolicyContext privacy = mock(PrivacyPolicyContext.class);
        when(privacy.policy()).thenReturn(policy);
        AllowedEnvironmentContext environment = mock(AllowedEnvironmentContext.class);
        when(environment.allows(schema, projectId, NOW)).thenReturn(true);
        VerifiedSpecification specification = mock(VerifiedSpecification.class);
        when(specification.scope()).thenReturn(scope);
        when(specification.dataSchema()).thenReturn(schema);
        when(specification.privacyPolicy()).thenReturn(privacy);
        when(specification.allowedEnvironment()).thenReturn(environment);
        when(specification.requestedAt()).thenReturn(NOW);
        return new SpecificationFixture(specification, scope, schema, policy, environment);
    }

    private void assertSpecificationRejected(Consumer<SpecificationFixture> mutation) {
        SpecificationFixture changed = specification();
        mutation.accept(changed);
        assertThatThrownBy(() -> invoke("requireSupportedSpecification",
            new Class<?>[]{VerifiedSpecification.class}, changed.specification()))
            .isInstanceOf(TestDataJourneyException.class);
    }

    private record SpecificationFixture(
        VerifiedSpecification specification,
        Scope scope,
        DataSchemaContext schema,
        PrivacyPolicyClaim policy,
        AllowedEnvironmentContext environment
    ) {
    }

    private void assertValidationFailure(JsonNode payload, UUID datasetId, DataSchemaContext schema, String message) {
        assertThatThrownBy(() -> invoke("validatePayload",
                new Class<?>[]{JsonNode.class, UUID.class, DataSchemaContext.class}, payload, datasetId, schema))
                .isInstanceOf(TestDataJourneyException.class)
                .hasMessageContaining(message);
    }

    private boolean validType(JsonNode value, DataField field) {
        return bool("validType", new Class<?>[]{JsonNode.class, DataField.class}, value, field);
    }

    private boolean bool(String method, Class<?>[] types, Object... arguments) {
        return invoke(method, types, arguments);
    }

    private R2dbcException databaseError(String sqlState) {
        return new R2dbcException("database", sqlState, 1) {
        };
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(String methodName, Class<?>[] parameterTypes, Object... arguments) {
        return (T) invokeOn(gateway, methodName, parameterTypes, arguments);
    }

    @SuppressWarnings("unchecked")
    private <T> T invokeStatic(String methodName, Class<?>[] parameterTypes, Object... arguments) {
        return (T) invokeOn(null, methodName, parameterTypes, arguments);
    }

    private Object invokeOn(Object target, String methodName, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = PostgresLocalJ6TestDataGateway.class.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return method.invoke(target, arguments);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
