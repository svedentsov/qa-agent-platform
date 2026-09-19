package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Objects;
import org.springframework.stereotype.Component;

/** Preserves exact received source values without masking or normalization. */
@Component
public final class PushGoldenExecutionSourcePreparation {
    public static final String VERSION="push-golden-execution-source-original-v2";
    private final ObjectMapper mapper=new ObjectMapper();

    /** Internal artifact payload; must not be stored as ordinary audit metadata. */
    public record PreparedSource(PushGoldenExecutionSourceSelector.PrivateSource content,
                                 String contentDigest, String preparationFingerprint, boolean changed) {
        @Override public String toString() { return "PreparedGoldenSource[REDACTED]"; }
    }

    public PreparedSource prepare(PushGoldenExecutionSourceSelector.PrivateSource source) {
        Objects.requireNonNull(source);
        // Preserve original values, including whitespace and Unicode form.
        // Upstream source hash is provenance, not exact-content identity.
        var fields=new LinkedHashMap<String,Object>();
        fields.put("version",VERSION);
        fields.put("title",source.title());
        fields.put("body",source.body());
        fields.put("campaignContext",source.campaignContext());
        fields.put("insightTitle",source.insightTitle());
        fields.put("insightDescription",source.insightDescription());
        String policyDigest=PushEvaluatorConfigurationFingerprint.digest(mapper,java.util.Map.of(
            "preparationVersion",VERSION));
        return new PreparedSource(source,PushEvaluatorConfigurationFingerprint.digest(mapper,fields),policyDigest,false);
    }
}
