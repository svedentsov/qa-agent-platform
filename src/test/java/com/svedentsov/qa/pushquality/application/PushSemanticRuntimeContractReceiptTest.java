package com.svedentsov.qa.pushquality.application;

import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PushSemanticRuntimeContractReceiptTest {
    private Map<String,String> fields() {
        return Map.of("rubricVersion","rubric-1","rubricDigest","a".repeat(64),"outputContractVersion","output-1",
            "effectiveOutputSchemaDigest","b".repeat(64),"securityPolicyDigest","c".repeat(64),
            "envelopeVersion","envelope-1","evidenceCanonicalizerVersion","canonicalizer-1");
    }
    @Test void canonicalDigestIgnoresMapOrderAndRejectsTampering() {
        var receipt=new PushSemanticRuntimeContractReceipt(PushSemanticRuntimeContractReceipt.VERSION,fields(),null);
        var reversed=new java.util.TreeMap<String,String>(java.util.Comparator.reverseOrder());reversed.putAll(fields());
        assertThat(new PushSemanticRuntimeContractReceipt(receipt.receiptVersion(),reversed,receipt.digest())).isEqualTo(receipt);
        reversed.put("rubricVersion","changed");
        assertThatThrownBy(()->new PushSemanticRuntimeContractReceipt(receipt.receiptVersion(),reversed,receipt.digest()))
            .hasMessage("Runtime receipt digest mismatch");
    }
    @Test void missingUnknownAndMalformedFieldsAreRejected() {
        for(var key:fields().keySet()) {
            var missing=new java.util.HashMap<>(fields());missing.remove(key);
            assertThatThrownBy(()->new PushSemanticRuntimeContractReceipt(PushSemanticRuntimeContractReceipt.VERSION,missing,null)).isInstanceOf(IllegalArgumentException.class);
        }
        var extra=new java.util.HashMap<>(fields());extra.put("privateInput","text");
        assertThatThrownBy(()->new PushSemanticRuntimeContractReceipt(PushSemanticRuntimeContractReceipt.VERSION,extra,null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void compareNeedsExplicitScopedSchemaAndKnownMismatchWinsOverMissingFields() {
        var receipt=new PushSemanticRuntimeContractReceipt(PushSemanticRuntimeContractReceipt.VERSION,fields(),null);
        assertThat(receipt.compare(fields(),"b".repeat(64))).isEqualTo(PushSemanticLlmSettingsPort.Match.MATCH);
        assertThat(receipt.compare(fields(),null)).isEqualTo(PushSemanticLlmSettingsPort.Match.UNKNOWN);
        assertThat(receipt.compare(fields(),"d".repeat(64))).isEqualTo(PushSemanticLlmSettingsPort.Match.MISMATCH);
        assertThat(receipt.compare(Map.of("rubricVersion","changed"),null)).isEqualTo(PushSemanticLlmSettingsPort.Match.MISMATCH);
    }
    @Test void captureUsesSecuredRequestContractsNotCallerProvidedCurrentDefaults() {
        var request=mock(PushSemanticLlmRequestSecurityGuard.SecuredRequest.class,RETURNS_DEEP_STUBS);
        when(request.taskContract().rubric().rubricVersion()).thenReturn("actual-rubric");
        when(request.taskContract().rubric().rubricDigest()).thenReturn("a".repeat(64));
        when(request.taskContract().outputSchema().outputContractVersion()).thenReturn("actual-output");
        when(request.taskContract().outputSchema().schemaDigest()).thenReturn("b".repeat(64));
        when(request.promptEnvelope().responseSchemaDigest()).thenReturn("d".repeat(64));
        when(request.securityPolicy().policyDigest()).thenReturn("c".repeat(64));
        var receipt=PushSemanticRuntimeContractReceipt.capture(request);
        assertThat(receipt.contracts()).containsEntry("rubricVersion","actual-rubric").containsEntry("outputContractVersion","actual-output");
        assertThat(receipt.contracts()).containsEntry("effectiveOutputSchemaDigest","d".repeat(64));
        verify(request.promptEnvelope(),never()).systemMessage();
        verify(request.promptEnvelope(),never()).userMessage();
    }
}
