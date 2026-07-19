package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.improvement.contract.ImprovementContractValues;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** One immutable, hash-bound item of a frozen post-run evidence package. */
public record PostRunEvidenceItem(
        UUID id,
        int ordinal,
        String itemType,
        String sourceRef,
        String sourceVersion,
        String contentHash,
        String integrityStatus,
        String trustLevel,
        Instant observedAt,
        Instant expiresAt,
        Map<String, Object> payload,
        String payloadHash
) {
    public PostRunEvidenceItem {
        if (id == null) {
            throw new IllegalArgumentException("ID элемента доказательств обязателен");
        }
        if (ordinal < 0) {
            throw new IllegalArgumentException("Порядковый номер элемента не может быть отрицательным");
        }
        itemType = required(itemType, "itemType");
        sourceRef = required(sourceRef, "sourceRef");
        sourceVersion = required(sourceVersion, "sourceVersion");
        contentHash = hash(contentHash, "contentHash");
        integrityStatus = required(integrityStatus, "integrityStatus");
        trustLevel = required(trustLevel, "trustLevel");
        if (observedAt == null) {
            throw new IllegalArgumentException("Время наблюдения обязательно");
        }
        if (expiresAt != null && !expiresAt.isAfter(observedAt)) {
            throw new IllegalArgumentException("Срок действия должен быть позже времени наблюдения");
        }
        payload = ImprovementContractValues.immutableMap(payload);
        payloadHash = hash(payloadHash, "payloadHash");
    }

    public boolean verifiedAt(Instant now) {
        return "VERIFIED".equals(integrityStatus)
                && now != null
                && !observedAt.isAfter(now)
                && (expiresAt == null || expiresAt.isAfter(now));
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " обязателен");
        }
        return value.trim();
    }

    private static String hash(String value, String field) {
        String result = required(value, field);
        if (!result.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " должен быть SHA-256");
        }
        return result;
    }
}
