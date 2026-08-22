package com.svedentsov.qa.pushquality.evaluatorquality.api;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.pushquality.evaluator-quality")
public record PushEvaluatorQualityFeatureProperties(
    boolean earlyUiEnabled,
    boolean fixtureModeAllowed,
    boolean readModelEnabled,
    boolean commandsEnabled,
    boolean canonicalRoutesEnabled
) {
}
