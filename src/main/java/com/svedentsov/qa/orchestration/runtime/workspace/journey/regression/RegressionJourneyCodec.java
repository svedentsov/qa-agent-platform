package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Сохраняемый JSON имеет отдельный хеш байтов помимо смыслового доменного хеша. */
final class RegressionJourneyCodec {

    private final ObjectMapper mapper;

    RegressionJourneyCodec(ObjectMapper mapper) {
        this.mapper = java.util.Objects.requireNonNull(mapper, "mapper");
    }

    Encoded encode(Object value) {
        try {
            String json = mapper.writeValueAsString(value);
            return new Encoded(json, sha256(json));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Не удалось закодировать неизменяемый документ J2", error);
        }
    }

    private String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 недоступен", error);
        }
    }

    record Encoded(String json, String hash) {
    }
}
