package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricCode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.PolicyStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.RiskMode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TaskType;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PushEvaluatorQualityPolicyPort {

    record StoredPolicy(
        UUID id,
        UUID projectId,
        String evaluatorCode,
        long version,
        PolicyStatus status,
        TaskType taskType,
        RiskMode riskMode,
        MetricCode primaryMetric,
        JsonNode policy,
        String contentHash,
        String authorId,
        Instant createdAt,
        Instant publishedAt,
        Instant retiredAt
    ) {
    }

    record CreateDraft(
        UUID id,
        UUID projectId,
        String evaluatorCode,
        TaskType taskType,
        RiskMode riskMode,
        MetricCode primaryMetric,
        JsonNode policy,
        String contentHash,
        String actorId,
        String idempotencyKeyHash,
        String requestHash,
        UUID correlationId,
        Instant now
    ) {
    }

    /**
     * One exact policy mutation in an all-LLM recommendation set. The
     * expected published identity fences a CREATE/REPLACE decision against a
     * concurrent policy change before any draft is written.
     */
    record RecommendedPolicyMutation(
        UUID id,
        String evaluatorCode,
        TaskType taskType,
        RiskMode riskMode,
        MetricCode primaryMetric,
        JsonNode policy,
        String contentHash,
        UUID expectedPublishedPolicyId,
        String expectedPublishedContentHash,
        String createIdempotencyKeyHash,
        String publishIdempotencyKeyHash,
        String publishRequestHash
    ) {
    }

    record PublishRecommendedPolicies(
        UUID receiptId,
        UUID projectId,
        String actorId,
        String commandIdempotencyKeyHash,
        String requestHash,
        UUID correlationId,
        Instant now,
        List<RecommendedPolicyMutation> mutations
    ) {
        public PublishRecommendedPolicies {
            mutations = List.copyOf(mutations);
        }
    }

    record RecommendedPolicyPublication(
        List<StoredPolicy> policies,
        boolean idempotentReplay
    ) {
        public RecommendedPolicyPublication {
            policies = List.copyOf(policies);
        }
    }

    Flux<StoredPolicy> list(UUID projectId, String evaluatorCode);

    Mono<StoredPolicy> find(UUID projectId, String evaluatorCode, long version);

    Mono<StoredPolicy> findPublished(UUID projectId, String evaluatorCode);

    Mono<StoredPolicy> createDraft(CreateDraft command);

    Mono<StoredPolicy> publish(
        UUID projectId,
        String evaluatorCode,
        long version,
        String expectedContentHash,
        String actorId,
        String idempotencyKeyHash,
        String requestHash,
        UUID correlationId,
        Instant now
    );

    /**
     * Publishes all requested policies in one database transaction. Either
     * every expected current policy is still exact and every new version is
     * published, or the complete set is rolled back.
     */
    Mono<RecommendedPolicyPublication> publishRecommended(
        PublishRecommendedPolicies command
    );
}
