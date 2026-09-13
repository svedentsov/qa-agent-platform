package com.svedentsov.qa.pushquality.evaluatorquality.application;

import reactor.core.publisher.Mono;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.*;

/** Internal coordinator boundary. Freeze resolved settings before planning; no defaults or operator API. */
public interface PushGoldenInferenceSettingsPort {
    record Snapshot(UUID principalGrantId, Settings settings, String hash) { }

    Mono<Snapshot> freeze(Lease lease, UUID datasetId, String role, UUID principalGrantId, Settings settings);
    Mono<Snapshot> require(Lease lease, UUID datasetId, String role);

    static String fingerprint(Settings settings) {
        PushGoldenInferenceProtocol.validateSettings(settings);
        String canonical=String.join("\n","golden-inference-settings-v1",settings.provider(),settings.model(),
            Integer.toString(settings.contextTokens()),Integer.toString(settings.maximumOutputTokens()),
            settings.temperature().stripTrailingZeros().toPlainString(),Integer.toString(settings.timeoutSeconds()));
        return PushGoldenInferenceProtocol.sha256(canonical.getBytes(StandardCharsets.UTF_8));
    }
}
