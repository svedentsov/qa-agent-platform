package com.svedentsov.qa.orchestration.runtime.delegation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementContractValues;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;

/** Delivers only an already persisted BACKGROUND_CHILD result; it never reruns child execution. */
@Component
class DurableDelegationReentryWorker {

    private final DurableDelegationStore store;
    private final DurableDelegationProperties properties;
    private final ObjectMapper objectMapper;
    private final DelegationDatabaseClock databaseClock;

    public DurableDelegationReentryWorker(
            DurableDelegationStore store,
            DurableDelegationProperties properties,
            DelegationDatabaseClock databaseClock,
            ObjectMapper objectMapper
    ) {
        this.store = Objects.requireNonNull(store, "store");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.databaseClock = Objects.requireNonNull(databaseClock, "databaseClock");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    public Mono<Boolean> runOnce() {
        if (!properties.isEnabled()) {
            return Mono.just(false);
        }
        return databaseClock.now().flatMap(databaseNow -> store.claimReentry(
                        properties.getWorkerId() + ":reentry",
                        databaseNow,
                        properties.getLeaseDuration()))
                .flatMap(this::deliver)
                .defaultIfEmpty(false);
    }

    private Mono<Boolean> deliver(DelegationReentryClaim claim) {
        DelegationLateResultDelivery projection;
        try {
            projection = projection(claim);
        } catch (RuntimeException error) {
            return retry(claim, error);
        }
        return databaseClock.now()
                .flatMap(databaseNow -> store.deliverReentryExactlyOnce(claim, projection, databaseNow))
                .onErrorResume(error -> retry(claim, error));
    }

    private Mono<Boolean> retry(DelegationReentryClaim claim, Throwable error) {
        String errorCategory = ImprovementContractValues.safeErrorSummary(error);
        return databaseClock.now().flatMap(failedAt -> store.retryReentry(
                claim,
                failedAt.plus(properties.getReentryRetryDelay()),
                "LATE_RESULT_DELIVERY_FAILED",
                "Late-result delivery failed: " + errorCategory,
                failedAt));
    }

    private DelegationLateResultDelivery projection(DelegationReentryClaim claim) {
        try {
            JsonNode result = objectMapper.readTree(claim.resultJson());
            JsonNode observation = result.path("observation");
            String content = text(observation, "messageContent");
            if (content == null || content.isBlank()) {
                content = text(observation, "summary");
            }
            content = AgentRuntimeRedactor.redactText(content);
            if (content == null || content.isBlank()) {
                content = claim.outcome() == DelegationOutcome.SUCCEEDED
                        ? "Background delegated task completed."
                        : "Background delegated task failed.";
            }
            return new DelegationLateResultDelivery(
                    content,
                    sha256(content));
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("persisted delegation result is invalid", error);
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }
}
