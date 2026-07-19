package com.svedentsov.qa.orchestration.runtime.delegation;

import java.time.Instant;
import java.util.Objects;

record DelegationContextEnvelope(
        String packetJson,
        String digest,
        String keyId,
        Instant expiresAt,
        String schemaVersion
) {
    public DelegationContextEnvelope {
        packetJson = DelegationValidation.jsonObject(packetJson, "packetJson");
        digest = DelegationValidation.fingerprint(digest, "digest");
        keyId = DelegationValidation.text(keyId, "keyId", 160);
        expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
        schemaVersion = DelegationValidation.text(schemaVersion, "schemaVersion", 32);
    }
}
