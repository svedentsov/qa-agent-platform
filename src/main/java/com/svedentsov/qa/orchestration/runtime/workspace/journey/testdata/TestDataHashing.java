package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;

/** Каноническое кодирование и SHA-256 для всех планов, действий, заявлений и документов J6. */
public final class TestDataHashing {
    private static final int MAX_DOCUMENT_BYTES = 4_194_304;

    private final ObjectMapper mapper;

    public TestDataHashing(ObjectMapper objectMapper) {
        ObjectMapper source = objectMapper == null
            ? new ObjectMapper().findAndRegisterModules()
            : objectMapper;
        this.mapper = source.copy()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    public String lifecycleHash(LifecycleDocument document) {
        JsonNode tree = mapper.valueToTree(Objects.requireNonNull(document, "document"));
        JsonNode envelopeNode = tree.get("envelope");
        if (!(envelopeNode instanceof ObjectNode envelope)) {
            throw new TestDataJourneyException(
                TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED,
                "Документ J6 не содержит оболочку целостности");
        }
        envelope.put("lifecycleHash", ZERO_SHA256);
        return hashCanonical(tree);
    }

    public String claimHash(Object claim) {
        return hashCanonical(Objects.requireNonNull(claim, "claim"));
    }

    public String verificationHash(ReceiptVerification verification) {
        ObjectNode tree = mapper.valueToTree(Objects.requireNonNull(verification, "verification"));
        tree.put("receiptHash", ZERO_SHA256);
        return hashCanonical(tree);
    }

    public String scopeHash(Scope scope) {
        return hashCanonical(Objects.requireNonNull(scope, "scope"));
    }

    public String policyActionHash(PreparePlanCommand command) {
        PreparePlanCommand value = Objects.requireNonNull(command, "command");
        Map<String, Object> action = new LinkedHashMap<>();
        action.put("operation", "VERIFY_TEST_DATA_POLICY");
        action.put("planId", value.planId());
        action.put("scope", value.scope());
        action.put("strategy", value.strategy());
        action.put("sourceClass", value.sourceClass());
        action.put("sensitivity", value.sensitivity());
        action.put("sourceSnapshotHash", value.sourceSnapshotHash());
        action.put("schemaHash", value.schemaHash());
        action.put("constraintsHash", value.constraintsHash());
        action.put("requestedRows", value.requestedRows());
        action.put("storageClass", value.storageClass());
        action.put("mutationMode", value.mutationMode());
        action.put("retentionSeconds", value.retentionSeconds());
        action.put("policyHash", value.policyClaim().policyHash());
        return hashCanonical(action);
    }

    public String provisionActionHash(TestDataPlan plan, java.util.UUID datasetId) {
        TestDataPlan value = Objects.requireNonNull(plan, "plan");
        return hashCanonical(Map.of(
            "operation", value.mutationMode().dangerous()
                ? ApprovalOperation.MUTATE_SOURCE.name()
                : ApprovalOperation.MATERIALIZE_REAL_DATA.name(),
            "datasetId", Objects.requireNonNull(datasetId, "datasetId"),
            "planId", value.envelope().planId(),
            "planHash", value.envelope().lifecycleHash(),
            "scopeHash", scopeHash(value.envelope().scope()),
            "strategy", value.envelope().strategy().name(),
            "sourceClass", value.envelope().sourceClass().name(),
            "sourceSnapshotHash", value.sourceSnapshotHash(),
            "policyHash", value.policyClaim().policyHash(),
            "mutationMode", value.mutationMode().name()
        ));
    }

    public String cleanupActionHash(IssuedDataset issued) {
        IssuedDataset value = Objects.requireNonNull(issued, "issued");
        return hashCanonical(Map.of(
            "operation", ApprovalOperation.CLEANUP_DATASET.name(),
            "datasetId", value.datasetId(),
            "planId", value.envelope().planId(),
            "issuanceHash", value.envelope().lifecycleHash(),
            "manifestHash", value.manifestHash(),
            "contentHash", value.contentHash(),
            "storageHandleHash", value.storageHandleHash(),
            "scopeHash", scopeHash(value.envelope().scope())
        ));
    }

    public String bindingsHash(List<BindingSpec> bindings) {
        return hashCanonical(Objects.requireNonNull(bindings, "bindings"));
    }

    public String audienceHash(List<BindingSpec> bindings) {
        List<Map<String, String>> audience = Objects.requireNonNull(bindings, "bindings").stream()
            .map(binding -> Map.of(
                "testId", binding.testId(),
                "environmentId", binding.environmentId()))
            .toList();
        return hashCanonical(audience);
    }

    public String evidenceChainHash(String... hashes) {
        return hashCanonical(List.of(hashes));
    }

    public EncodedDocument encode(LifecycleDocument document) {
        String json = canonicalJson(Objects.requireNonNull(document, "document"));
        int size = json.getBytes(StandardCharsets.UTF_8).length;
        if (size > MAX_DOCUMENT_BYTES) {
            throw new TestDataJourneyException(
                TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED,
                "Документ J6 превышает безопасный размер");
        }
        return new EncodedDocument(json, sha256(json));
    }

    public String hashCanonical(Object value) {
        return sha256(canonicalJson(Objects.requireNonNull(value, "value")));
    }

    public String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(Objects.requireNonNull(value, "value").getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 недоступен", error);
        }
    }

    private String canonicalJson(Object value) {
        try {
            JsonNode tree = value instanceof JsonNode node ? node : mapper.valueToTree(value);
            return mapper.writeValueAsString(canonical(tree));
        } catch (JsonProcessingException | IllegalArgumentException error) {
            throw new TestDataJourneyException(
                TestDataFailureCode.DOCUMENT_INTEGRITY_FAILED,
                "Не удалось канонически закодировать документ J6", error);
        }
    }

    private Object canonical(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node instanceof ObjectNode object) {
            Map<String, Object> result = new TreeMap<>();
            object.properties().forEach(field -> result.put(field.getKey(), canonical(field.getValue())));
            return result;
        }
        if (node instanceof ArrayNode array) {
            List<Object> result = new ArrayList<>(array.size());
            array.forEach(item -> result.add(canonical(item)));
            return result;
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        if (node.isIntegralNumber()) {
            return node.bigIntegerValue();
        }
        if (node.isFloatingPointNumber()) {
            return node.decimalValue();
        }
        return node.asText();
    }

    public record EncodedDocument(String json, String documentHash) {
        public EncodedDocument {
            json = Objects.requireNonNull(json, "json");
            documentHash = TestDataContracts.sha256(documentHash, "documentHash");
        }
    }
}
