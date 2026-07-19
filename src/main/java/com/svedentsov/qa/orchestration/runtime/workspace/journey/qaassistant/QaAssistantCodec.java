package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

final class QaAssistantCodec {

    private final ObjectMapper mapper;

    QaAssistantCodec(ObjectMapper mapper) {
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    Encoded encode(Object value) {
        try {
            String json = mapper.writeValueAsString(value);
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(json.getBytes(StandardCharsets.UTF_8)));
            return new Encoded(json, hash);
        } catch (JsonProcessingException | NoSuchAlgorithmException error) {
            throw new IllegalStateException("Не удалось закодировать снимок J8", error);
        }
    }

    QaAssistantContracts.AssistantSessionSnapshot decode(String json) {
        try {
            return mapper.readValue(
                json,
                QaAssistantContracts.AssistantSessionSnapshot.class
            );
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Не удалось прочитать снимок J8", error);
        }
    }

    record Encoded(String json, String hash) {
    }
}
