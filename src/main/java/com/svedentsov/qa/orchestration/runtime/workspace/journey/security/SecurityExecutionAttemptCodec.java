package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.AuthoritativeSecurityExecution;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SecurityExecutionHandle;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SecurityExecutionRequest;

/** Exact JSON and digest codec for the V392 attempt ledger. */
final class SecurityExecutionAttemptCodec {

    private final ObjectMapper mapper;

    SecurityExecutionAttemptCodec(ObjectMapper source) {
        ObjectMapper base = source == null
            ? new ObjectMapper().findAndRegisterModules()
            : source;
        this.mapper = base.copy().findAndRegisterModules()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature())
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
    }

    Encoded encode(Object value) {
        try {
            String json = mapper.writeValueAsString(Objects.requireNonNull(value, "value"));
            return new Encoded(json, sha256(json));
        } catch (Exception error) {
            throw new IllegalArgumentException("J5_EXECUTION_ATTEMPT_ENCODING_FAILED", error);
        }
    }

    SecurityExecutionRequest request(String json) {
        return decode(json, SecurityExecutionRequest.class,
            "J5_EXECUTION_REQUEST_DECODING_FAILED");
    }

    SecurityExecutionHandle handle(String json) {
        return decode(json, SecurityExecutionHandle.class,
            "J5_EXECUTION_HANDLE_DECODING_FAILED");
    }

    AuthoritativeSecurityExecution official(String json) {
        return decode(json, AuthoritativeSecurityExecution.class,
            "J5_EXECUTION_OFFICIAL_DECODING_FAILED");
    }

    private <T> T decode(String json, Class<T> type, String code) {
        try {
            return mapper.readValue(Objects.requireNonNull(json, "json"), type);
        } catch (Exception error) {
            throw new IllegalArgumentException(code, error);
        }
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    record Encoded(String json, String hash) {
    }
}
