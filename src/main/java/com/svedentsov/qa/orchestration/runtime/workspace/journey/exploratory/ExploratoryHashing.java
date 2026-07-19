package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.*;

/** Единый расчёт контрольных сумм и точных ключей повтора J4. */
public final class ExploratoryHashing {

    private final ObjectMapper mapper;

    public ExploratoryHashing(ObjectMapper mapper) {
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    public String planHash(ExplorationPlan value) {
        return hashWithout(value, "planHash", "idempotencyKey");
    }

    public String policyDecisionHash(PolicyDecision value) {
        return hashWithout(value, "decisionHash");
    }

    public String actionPlanHash(List<ActionIntent> actions) {
        return hash(actions);
    }

    public String openRequestHash(OpenSessionRequest value) {
        return hashWithout(value, "requestHash");
    }

    public String actionRequestHash(PerformActionRequest value) {
        return hashWithout(value, "requestHash");
    }

    public String closeRequestHash(CloseSessionRequest value) {
        return hashWithout(value, "requestHash");
    }

    public String sessionReceiptHash(VerifiedSessionReceipt value) {
        return hashWithout(value, "receiptHash");
    }

    public String actionReceiptHash(VerifiedActionReceipt value) {
        return hashWithout(value, "receiptHash");
    }

    public String closedReceiptHash(VerifiedSessionClosedReceipt value) {
        return hashWithout(value, "receiptHash");
    }

    public String traceEntryHash(ActionTraceEntry value) {
        return hashWithout(value, "entryHash");
    }

    /** Этот формат намеренно прост, чтобы PostgreSQL мог независимо повторить расчёт. */
    public String traceHash(List<ActionTraceEntry> trace) {
        String joined = String.join(",", trace.stream().map(ActionTraceEntry::entryHash).toList());
        return sha256(joined);
    }

    public String runHash(ExplorationRun value) {
        return hashWithout(value, "runHash", "idempotencyKey");
    }

    public String findingPackageHash(FindingPackage value) {
        return hashWithout(value, "packageHash", "idempotencyKey");
    }

    public String humanReviewHash(VerifiedHumanReview value) {
        return hashWithout(value, "reviewHash", "idempotencyKey");
    }

    public EncodedDocument encode(Object value) {
        try {
            String json = mapper.writeValueAsString(value);
            return new EncodedDocument(json, sha256(json));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Не удалось закодировать неизменяемый документ J4", error);
        }
    }

    public static String planKey(ExplorationPlan plan) {
        return "j4-plan:" + plan.scope().workspaceId() + ":" + plan.journeyId() + ":"
            + plan.planId() + ":" + shortHash(plan.planHash());
    }

    public static String runKey(UUID runId, ExplorationPlan plan) {
        return runKey(runId, plan.scope(), plan.journeyId(), plan.planHash());
    }

    public static String runKey(UUID runId, Scope scope, UUID journeyId, String planHash) {
        return "j4-run:" + scope.workspaceId() + ":" + journeyId + ":"
            + runId + ":" + shortHash(planHash);
    }

    public static String openSessionKey(UUID runId, ExplorationPlan plan, String actionPlanHash) {
        return "j4-browser-open:" + plan.scope().workspaceId() + ":" + runId + ":" + shortHash(actionPlanHash);
    }

    public static String actionKey(UUID runId, ActionIntent intent, String requestSeedHash) {
        return "j4-browser-action:" + runId + ":" + intent.sequence() + ":" + shortHash(requestSeedHash);
    }

    public static String closeSessionKey(UUID runId, String traceHash) {
        return "j4-browser-close:" + runId + ":" + shortHash(traceHash);
    }

    public static String findingKey(UUID packageId, ExplorationRun run) {
        return "j4-findings:" + run.scope().workspaceId() + ":" + run.runId() + ":"
            + packageId + ":" + shortHash(run.runHash());
    }

    public static String reviewKey(HumanReviewClaim claim) {
        return "j4-review:" + claim.scope().workspaceId() + ":" + claim.packageId() + ":"
            + claim.reviewId() + ":" + shortHash(claim.packageHash());
    }

    private String hashWithout(Object value, String... removedFields) {
        JsonNode tree = mapper.valueToTree(value);
        if (!(tree instanceof ObjectNode object)) {
            throw new IllegalArgumentException("Для контрольной суммы ожидается объект");
        }
        for (String field : removedFields) {
            object.remove(field);
        }
        try {
            return sha256(mapper.writeValueAsBytes(object));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Не удалось получить каноническое представление J4", error);
        }
    }

    private String hash(Object value) {
        try {
            return sha256(mapper.writeValueAsBytes(value));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Не удалось получить каноническое представление J4", error);
        }
    }

    private static String shortHash(String hash) {
        return sha256Value(hash).substring(0, 16);
    }

    private static String sha256Value(String value) {
        String result = value == null ? "" : value.strip().toLowerCase(java.util.Locale.ROOT);
        if (!result.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Ожидалась контрольная сумма SHA-256");
        }
        return result;
    }

    private static String sha256(String value) {
        return sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 недоступен", error);
        }
    }

    public record EncodedDocument(String json, String documentHash) {
        public EncodedDocument {
            json = Objects.requireNonNull(json, "json");
            documentHash = sha256Value(documentHash);
        }
    }
}
