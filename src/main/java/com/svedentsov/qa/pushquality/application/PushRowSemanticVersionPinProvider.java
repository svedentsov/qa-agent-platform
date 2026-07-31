package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticVersionSnapshot;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

import static com.svedentsov.qa.pushquality.domain
        .PushRemediationContracts.REMEDIATION_VERSION;

/**
 * Captures the approved prompt-free runtime facts before row admission.
 */
@Component
public final class PushRowSemanticVersionPinProvider {

    private static final String HASH_PATTERN = "[0-9a-f]{64}";

    private final PushSemanticOllamaCapabilityProbe capabilities;

    public PushRowSemanticVersionPinProvider(
            PushSemanticOllamaCapabilityProbe capabilities
    ) {
        this.capabilities = Objects.requireNonNull(
                capabilities,
                "capabilities"
        );
    }

    public Mono<SemanticVersionSnapshot> capture() {
        return capabilities.probe()
                .map(decision -> decision.compatible()
                        && decision.runtimeFingerprint() != null
                        && decision.runtimeFingerprint().matches(
                        HASH_PATTERN
                )
                        ? available(
                        decision.profileVersion(),
                        decision.runtimeFingerprint()
                )
                        : unavailable())
                .onErrorReturn(unavailable());
    }

    private static SemanticVersionSnapshot available(
            String capabilityProfileVersion,
            String modelFingerprint
    ) {
        return new SemanticVersionSnapshot(
                PushRowSemanticRuntimeService.INITIAL_PROMPT_SET_VERSION,
                PushSemanticRubricContracts.REGISTRY_VERSION,
                capabilityProfileVersion,
                modelFingerprint,
                PushRowSemanticRuntimeService
                        .CALIBRATION_PROFILE_VERSION,
                REMEDIATION_VERSION
        );
    }

    private static SemanticVersionSnapshot unavailable() {
        return new SemanticVersionSnapshot(
                null,
                null,
                null,
                null,
                null,
                REMEDIATION_VERSION
        );
    }
}
