package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Source-free LLM-boundary receipt. Not a complete pipeline or material attestation. */
public record PushSemanticRuntimeContractReceipt(String receiptVersion, Map<String,String> contracts, String digest) {
    public static final String VERSION="push-semantic-runtime-contract-receipt-v1";
    private static final ObjectMapper MAPPER=new ObjectMapper();
    private static final Set<String> FIELDS=Set.of("rubricVersion","rubricDigest","outputContractVersion",
        "effectiveOutputSchemaDigest","securityPolicyDigest","envelopeVersion","evidenceCanonicalizerVersion");

    public PushSemanticRuntimeContractReceipt {
        if (!VERSION.equals(receiptVersion)) throw new IllegalArgumentException("Unsupported runtime receipt");
        contracts=Map.copyOf(Objects.requireNonNull(contracts));
        if (!contracts.keySet().equals(FIELDS) || contracts.values().stream().anyMatch(value->value.isBlank() || value.length()>255)) {
            throw new IllegalArgumentException("Exact runtime receipt fields required");
        }
        for(var name:Set.of("rubricDigest","effectiveOutputSchemaDigest","securityPolicyDigest")) {
            if (!contracts.get(name).matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Invalid runtime contract digest");
        }
        var calculated=PushEvaluatorConfigurationFingerprint.digest(MAPPER,Map.of("receiptVersion",receiptVersion,"contracts",contracts));
        if (digest!=null && !digest.equals(calculated)) throw new IllegalArgumentException("Runtime receipt digest mismatch");
        digest=calculated;
    }

    /** Scoped expectation must be derived for the attested exact batch, never from a base schema. */
    public PushSemanticLlmSettingsPort.Match compare(Map<String,String> expectedContracts, String expectedScopedSchemaDigest) {
        if (expectedContracts==null) return PushSemanticLlmSettingsPort.Match.UNKNOWN;
        var result=PushSemanticLlmSettingsPort.Match.MATCH;
        for(var field:FIELDS) {
            var wanted=field.equals("effectiveOutputSchemaDigest") ? expectedScopedSchemaDigest : expectedContracts.get(field);
            if (wanted==null) result=PushSemanticLlmSettingsPort.Match.UNKNOWN;
            else if (!wanted.equals(contracts.get(field))) return PushSemanticLlmSettingsPort.Match.MISMATCH;
        }
        return result;
    }

    /** Capture only at execution; never call while interpreting a historical missing receipt. */
    public static PushSemanticRuntimeContractReceipt capture(PushSemanticLlmRequestSecurityGuard.SecuredRequest request) {
        var contract=Objects.requireNonNull(request).taskContract();
        return new PushSemanticRuntimeContractReceipt(VERSION,Map.of(
            "rubricVersion",contract.rubric().rubricVersion(),
            "rubricDigest",contract.rubric().rubricDigest(),
            "outputContractVersion",contract.outputSchema().outputContractVersion(),
            "effectiveOutputSchemaDigest",request.promptEnvelope().responseSchemaDigest(),
            "securityPolicyDigest",request.securityPolicy().policyDigest(),
            "envelopeVersion",com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ENVELOPE_VERSION,
            "evidenceCanonicalizerVersion",PushSemanticEvidenceCanonicalizer.VERSION),null);
    }
}
