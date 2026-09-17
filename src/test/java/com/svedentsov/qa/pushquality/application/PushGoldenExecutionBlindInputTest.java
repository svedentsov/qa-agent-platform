package com.svedentsov.qa.pushquality.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class PushGoldenExecutionBlindInputTest {
    private String envelope() {
        return """
            {"version":"golden-execution-candidate-v1","sourceClassification":"EXECUTION_DERIVED","controlEligible":false,
             "content":{"title":"input","body":"body","campaignContext":null,"insightTitle":null,"insightDescription":null,"sourceContentHash":"PRIVATE"},
             "authorOnly":{"proposedExpectedResult":"FAIL","rationale":"PRIVATE","source":"PRIVATE","votes":["PRIVATE"]}}
            """;
    }
    private PushGoldenExecutionBlindInput decode(String json) throws Exception {
        var bytes=json.getBytes(StandardCharsets.UTF_8);
        return PushGoldenExecutionBlindInput.decode(bytes,HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
    }
    @Test void excludesAllAuthorHintsAndProvenanceByConstruction() throws Exception {
        var result=decode(envelope());
        assertThat(result.title()).isEqualTo("input");
        assertThat(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(result)).doesNotContain("PRIVATE","FAIL","sourceContentHash","authorOnly");
        assertThat(result.toString()).doesNotContain("input","body");
    }
    @Test void rejectsDigestMismatchClassificationAndDuplicateFields() {
        assertThatThrownBy(()->PushGoldenExecutionBlindInput.decode(envelope().getBytes(StandardCharsets.UTF_8),"a".repeat(64)))
            .hasMessage("GOLDEN_EXECUTION_BLIND_INPUT_INVALID");
        for(var invalid:new String[]{envelope()+"{\"private\":true}",envelope().replace("false","true"),envelope().replace("EXECUTION_DERIVED","INDEPENDENT"),
            envelope().replace("\"title\":\"input\"","\"title\":\"input\",\"title\":\"PRIVATE\"")}) {
            assertThatThrownBy(()->decode(invalid)).hasMessage("GOLDEN_EXECUTION_BLIND_INPUT_INVALID").hasNoCause();
        }
    }
}
