package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static com.svedentsov.qa.pushquality.application.PushEvaluatorControlAdmissionSnapshot.State.*;

class PushEvaluatorControlAdmissionSnapshotTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final UUID project = UUID.randomUUID();
    private final UUID version = UUID.randomUUID();
    private final PushEvaluatorTestDependencies snapshot = new PushEvaluatorTestDependencies(
        PushEvaluatorTestDependencies.VERSION, project, version, "a".repeat(64),
        ExecutionMechanism.DETERMINISTIC, null, null, null, List.of(), Map.of("testContract", "v1"), null);

    private PushEvaluatorControlAdmissionSnapshot read(String json) {
        return PushEvaluatorControlAdmissionSnapshot.read(PushEvaluatorControlAdmissionSnapshot.VERSION, json, project, version);
    }

    @Test void preservesExactPersistedSnapshot() throws Exception {
        var result = read(mapper.writeValueAsString(snapshot));
        assertThat(result.state()).isEqualTo(AVAILABLE);
        assertThat(result.dependencies()).isEqualTo(snapshot);
    }

    @Test void absentHistoryStaysAbsent() {
        var result = PushEvaluatorControlAdmissionSnapshot.read(null, null, project, version);
        assertThat(result.state()).isEqualTo(ABSENT);
        assertThat(result.dependencies()).isNull();
    }

    @Test void missingOrTamperedFingerprintIsNotGeneratedDuringRead() {
        ObjectNode tree = mapper.valueToTree(snapshot);
        tree.remove("fingerprint");
        assertThat(read(tree.toString()).state()).isEqualTo(INVALID);
        tree.put("fingerprint", "b".repeat(64));
        assertThat(read(tree.toString()).state()).isEqualTo(INVALID);
    }

    @Test void unknownFieldsAndNullsFailClosed() {
        ObjectNode tree = mapper.valueToTree(snapshot);
        tree.put("privatePrompt", "must-not-escape");
        var result = read(tree.toString());
        assertThat(result.state()).isEqualTo(INVALID);
        assertThat(result.toString()).doesNotContain("must-not-escape");
        tree.remove("privatePrompt");
        tree.putNull("references");
        assertThat(read(tree.toString()).state()).isEqualTo(INVALID);
    }

    @Test void partialOrUnknownFormatIsInvalidNotAbsent() throws Exception {
        assertThat(read(null).state()).isEqualTo(INVALID);
        assertThat(PushEvaluatorControlAdmissionSnapshot.read("future-format", mapper.writeValueAsString(snapshot),
            project, version).state()).isEqualTo(INVALID);
        assertThat(PushEvaluatorControlAdmissionSnapshot.read(null, "{}", project, version).state()).isEqualTo(INVALID);
    }

    @Test void exactProjectAndVersionAreRequired() throws Exception {
        String json = mapper.writeValueAsString(snapshot);
        assertThat(PushEvaluatorControlAdmissionSnapshot.read(PushEvaluatorControlAdmissionSnapshot.VERSION,
            json, UUID.randomUUID(), version).state()).isEqualTo(INVALID);
        assertThat(PushEvaluatorControlAdmissionSnapshot.read(PushEvaluatorControlAdmissionSnapshot.VERSION,
            json, project, UUID.randomUUID()).state()).isEqualTo(INVALID);
    }

    @Test void malformedDuplicateTrailingAndOversizedJsonAreRejected() throws Exception {
        String json = mapper.writeValueAsString(snapshot);
        for (String malformed : List.of("null", "[]", "{", json + " {}", " ".repeat(1_000_001),
            json.replaceFirst("\\{", "{\"fingerprint\":\"" + snapshot.fingerprint() + "\","))) {
            assertThat(read(malformed).state()).isEqualTo(INVALID);
        }
    }

    private PushEvaluatorTestDependencies llmSnapshot() {
        var fixture = new PushEvaluatorDiagnosticFixture();
        var inference = PushSemanticResolvedInferenceManifest.resolve(
            com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            fixture.version.modelConfiguration());
        return new PushEvaluatorTestDependencies(PushEvaluatorTestDependencies.VERSION, project, version,
            "a".repeat(64), ExecutionMechanism.LLM, inference,
            new com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.TransportConfiguration(
                "transport-v1", 120000, 3000, 1000000),
            new PushEvaluatorTestDependencies.Capability("capability-v1", "b".repeat(64)),
            List.of(), Map.of("testContract", "v1"), null);
    }

    @Test void llmSnapshotRoundTripsWithoutReResolvingRuntime() throws Exception {
        var historical = llmSnapshot();
        var result = read(mapper.writeValueAsString(historical));
        assertThat(result.state()).isEqualTo(AVAILABLE);
        assertThat(result.dependencies()).isEqualTo(historical);
    }

    @Test void llmOptionsCannotUseImplicitDefaultsOrScalarCoercion() {
        ObjectNode tree = mapper.valueToTree(llmSnapshot());
        ObjectNode options = (ObjectNode) tree.path("inference").path("options");
        int seed = options.path("seed").asInt();
        options.remove("seed");
        assertThat(read(tree.toString()).state()).isEqualTo(INVALID);
        options.putNull("seed");
        assertThat(read(tree.toString()).state()).isEqualTo(INVALID);
        options.put("seed", Integer.toString(seed));
        assertThat(read(tree.toString()).state()).isEqualTo(INVALID);
        options.put("seed", seed);
        ((ObjectNode) tree.path("inference")).remove("manifestDigest");
        assertThat(read(tree.toString()).state()).isEqualTo(INVALID);
    }
}
