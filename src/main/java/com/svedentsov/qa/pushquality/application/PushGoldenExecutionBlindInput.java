package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Private projection for an already authorized assignment, never an authorization or an oracle. */
public record PushGoldenExecutionBlindInput(String title,String body,String campaignContext,
                                            String insightTitle,String insightDescription) {
    @Override public String toString() { return "GoldenExecutionBlindInput[REDACTED]"; }

    /** Caller checks assignment/lease and retention, and supplies the persisted immutable artifact digest. */
    public static PushGoldenExecutionBlindInput decode(byte[] envelope,String expectedArtifactHash) {
        try {
            if(envelope==null || envelope.length==0 || envelope.length>65536
                || expectedArtifactHash==null || !expectedArtifactHash.matches("[a-f0-9]{64}")) throw invalid();
            var digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(envelope));
            if(!digest.equals(expectedArtifactHash)) throw invalid();
            var root=new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(envelope);
            if(root==null || !root.isObject() || !"golden-execution-candidate-v1".equals(root.path("version").asText())
                || !"EXECUTION_DERIVED".equals(root.path("sourceClassification").asText())
                || !root.path("controlEligible").isBoolean() || root.path("controlEligible").asBoolean()) throw invalid();
            var content=root.path("content");
            if(!content.isObject()) throw invalid();
            // Deliberately never bind authorOnly, provenance, original hashes, predictions, or votes.
            return new PushGoldenExecutionBlindInput(field(content,"title"),field(content,"body"),
                field(content,"campaignContext"),field(content,"insightTitle"),field(content,"insightDescription"));
        } catch(Exception error) {
            // Parsing exceptions may quote private input. Do not propagate them as a cause or message.
            throw invalid();
        }
    }
    private static String field(com.fasterxml.jackson.databind.JsonNode content,String name) {
        var value=content.get(name);
        if(value==null) throw invalid();
        if(value.isNull()) return null;
        if(!value.isTextual()) throw invalid();
        return value.textValue();
    }
    private static PushQualityFailure invalid() {
        return new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT,"GOLDEN_EXECUTION_BLIND_INPUT_INVALID");
    }
}
