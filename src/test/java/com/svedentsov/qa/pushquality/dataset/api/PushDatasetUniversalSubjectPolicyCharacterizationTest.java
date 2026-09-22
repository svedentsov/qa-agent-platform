package com.svedentsov.qa.pushquality.dataset.api;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushDatasetUniversalSubjectPolicyCharacterizationTest {

    private static final Path PRODUCT = Path.of(
        "docs/plans/push-content-quality-gate/50-push-quality-datasets/"
            + "00-product-scope-and-data-contract.md"
    );
    private static final Path SUBJECT_CONTRACTS = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/dataset/domain/"
            + "PushDatasetSubjectContracts.java"
    );
    private static final Path REGISTRY = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/dataset/application/"
            + "VersionedDatasetSubjectAdapterRegistry.java"
    );
    private static final Path PUSH_ADAPTER = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/dataset/application/"
            + "PushMessageEvaluatorDatasetSubjectAdapter.java"
    );
    private static final Path FRONTEND_REGISTRY = Path.of(
        "src/main/resources/frontend/src/features/push-quality/"
            + "pushDatasetSubjectAdapterRegistry.ts"
    );

    @Test
    void p012DefinesExactTypedBundleAndKeepsExecutionSeparate() throws IOException {
        String product = normalized(PRODUCT);

        assertThat(product)
            .contains("### P0-12: universal subject contract")
            .contains("subjectType")
            .contains("adapterVersion")
            .contains("inputSchema = schemaId + version + fingerprint")
            .contains("expectedOutputSchema = schemaId + version + fingerprint")
            .contains("oracleSchema = schemaId + version + fingerprint")
            .contains("metricSet = schemaId + version + fingerprint")
            .contains("`PUSH_MESSAGE_EVALUATOR@1`")
            .contains("создаётся новый canonical dataset descriptor с новым `datasetId`")
            .contains("не создаёт `AGENT_VERSION` run target")
            .contains("P0-10/P4");
    }

    @Test
    void backendRegistryRequiresAnExactTypedAdapter() throws IOException {
        String contracts = Files.readString(SUBJECT_CONTRACTS);
        String registry = Files.readString(REGISTRY);
        String adapter = Files.readString(PUSH_ADAPTER);

        assertThat(contracts)
            .contains("record VersionedSubjectSchema(")
            .contains("String subjectType")
            .contains("int adapterVersion")
            .contains("SchemaReference inputSchema")
            .contains("SchemaReference expectedOutputSchema")
            .contains("SchemaReference oracleSchema")
            .contains("SchemaReference metricSet");
        assertThat(registry)
            .contains("PUSH_DATASET_SUBJECT_ADAPTER_DUPLICATE")
            .contains("PUSH_DATASET_SUBJECT_ADAPTER_REQUIRED")
            .contains("PUSH_DATASET_SUBJECT_SCHEMA_UNSUPPORTED")
            .contains("new Key(schema.subjectType(), schema.adapterVersion())");
        assertThat(adapter)
            .contains("SUBJECT_TYPE = \"PUSH_MESSAGE_EVALUATOR\"")
            .contains("reference(\"push-dataset-input-v1\", 1)")
            .contains("reference(\"push-message-expected-output\", 1)")
            .contains("reference(\"push-dataset-oracle-v1\", 1)")
            .contains("reference(\"push-message-metrics\", 1)");
    }

    @Test
    void frontendRegistryMatchesTheCompleteBundleWithoutGenericEditorFallback()
        throws IOException {
        String frontend = Files.readString(FRONTEND_REGISTRY);

        assertThat(frontend)
            .contains("expectedOutputSchema: PushDatasetSchemaReference")
            .contains("oracleSchema: PushDatasetSchemaReference")
            .contains("metricSet: PushDatasetSchemaReference")
            .contains("const schemaMatches")
            .contains("sameReference(expected.inputSchema, received.inputSchema)")
            .contains("sameReference(expected.expectedOutputSchema")
            .contains("sameReference(expected.oracleSchema")
            .contains("sameReference(expected.metricSet")
            .contains("no generic JSON editor exists as a fallback")
            .contains("PUSH_DATASET_SUBJECT_EDITOR_SCHEMA_MISMATCH");
    }

    private static String normalized(Path path) throws IOException {
        return Files.readString(path).replaceAll("\\s+", " ").trim();
    }
}
