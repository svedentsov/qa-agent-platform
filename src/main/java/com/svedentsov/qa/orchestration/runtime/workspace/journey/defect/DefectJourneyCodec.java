package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * JSON сохраняется вместе с SHA-256 его точных байтов.
 */
final class DefectJourneyCodec {

    private final ObjectMapper mapper;

    DefectJourneyCodec(ObjectMapper mapper) {
        this.mapper = java.util.Objects.requireNonNull(mapper, "mapper");
    }

    Encoded encode(Object value) {
        try {
            String json = mapper.writeValueAsString(value);
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            return new Encoded(json, hash);
        } catch (JsonProcessingException | NoSuchAlgorithmException error) {
            throw new IllegalStateException("Не удалось закодировать снимок J3", error);
        }
    }

    DefectJourneyContracts.JourneySnapshot decodeSnapshot(String json) {
        try {
            DefectJourneyContracts.JourneySnapshot snapshot = mapper.readValue(
                java.util.Objects.requireNonNull(json, "json"),
                DefectJourneyContracts.JourneySnapshot.class
            );
            DefectJourneyIntegrity.requireSnapshot(snapshot);
            return snapshot;
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Не удалось прочитать сохранённый снимок J3", error);
        }
    }

    record Encoded(String json, String hash) {
    }
}
