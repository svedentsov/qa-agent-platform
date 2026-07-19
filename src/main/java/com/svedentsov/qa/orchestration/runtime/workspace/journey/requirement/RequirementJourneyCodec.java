package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.*;

/** Canonical UTF-8 encoding for preparation, approval, publication, and server receipts. */
final class RequirementJourneyCodec {

    private static final int MAX_DOCUMENT_BYTES = 1_048_576;
    private static final int MAX_RECEIPT_BYTES = 262_144;
    private final ObjectMapper mapper;
    private static final TypeReference<List<TestCase>> TEST_CASES = new TypeReference<>() { };
    private static final TypeReference<Map<String, Object>> PREPARATION_MAP =
            new TypeReference<>() { };
    private static final Set<String> PREPARATION_FIELDS = Set.of(
            "schemaVersion", "journeyId", "workspaceId", "requestKey", "tenantId",
            "projectId", "sessionId", "createdBy", "state", "clarificationQuestions",
            "blockers", "requirementId", "requirementHash", "requirementJson",
            "risksJson", "planJson", "candidatesJson", "duplicateScanJson",
            "qualityReviewsJson", "changeSetId", "changeSetHash", "changeSetJson");

    RequirementJourneyCodec(ObjectMapper objectMapper) {
        ObjectMapper source = objectMapper == null
                ? new ObjectMapper().findAndRegisterModules()
                : objectMapper;
        mapper = source.copy()
                .findAndRegisterModules()
                .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature());
        mapper.getFactory().setStreamReadConstraints(StreamReadConstraints.builder()
                .maxNestingDepth(48)
                .maxStringLength(MAX_DOCUMENT_BYTES)
                .maxNumberLength(64)
                .build());
    }

    EncodedPreparation encodePreparation(PrepareCommand command, PreparationDecision decision) {
        PrepareCommand value = Objects.requireNonNull(command, "command");
        PreparationDecision outcome = Objects.requireNonNull(decision, "decision");
        EncodedPayload requirement = encode(value.requirement(), MAX_DOCUMENT_BYTES, "requirement");
        EncodedPayload risks = encode(value.risks(), MAX_DOCUMENT_BYTES, "risks");
        EncodedPayload plan = encode(value.plan(), MAX_DOCUMENT_BYTES, "test plan");
        EncodedPayload candidates = encode(value.candidates(), MAX_DOCUMENT_BYTES, "test candidates");
        EncodedPayload duplicateScan = encode(value.duplicateScan(), MAX_DOCUMENT_BYTES, "duplicate scan");
        EncodedPayload qualityReviews = encode(
                value.qualityReviews(), MAX_DOCUMENT_BYTES, "quality reviews");
        EncodedPayload changeSet = outcome.changeSet() == null
                ? EncodedPayload.empty()
                : encode(outcome.changeSet(), MAX_DOCUMENT_BYTES, "change set");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("schemaVersion", "j1-requirement-v1");
        payload.put("journeyId", value.journeyId().toString());
        payload.put("workspaceId", value.workspaceId().toString());
        payload.put("requestKey", value.requestKey());
        payload.put("tenantId", value.scope().tenantId());
        payload.put("projectId", value.scope().projectId().toString());
        payload.put("sessionId", value.scope().sessionId().toString());
        payload.put("createdBy", value.createdBy());
        payload.put("state", outcome.state().name());
        payload.put("clarificationQuestions", outcome.clarificationQuestions());
        payload.put("blockers", outcome.blockers());
        payload.put("requirementId", value.requirement().requirementId().toString());
        payload.put("requirementHash", requirement.digest());
        payload.put("requirementJson", requirement.json());
        payload.put("risksJson", risks.json());
        payload.put("planJson", plan.json());
        payload.put("candidatesJson", candidates.json());
        payload.put("duplicateScanJson", duplicateScan.json());
        payload.put("qualityReviewsJson", qualityReviews.json());
        payload.put("changeSetId", outcome.changeSet() == null
                ? "" : outcome.changeSet().changeSetId().toString());
        payload.put("changeSetHash", changeSet.digest());
        payload.put("changeSetJson", changeSet.json());
        EncodedPayload encoded = encode(payload, MAX_DOCUMENT_BYTES, "preparation payload");
        return new EncodedPreparation(
                encoded, requirement, risks, plan, candidates, duplicateScan, qualityReviews, changeSet);
    }

    EncodedPayload encodeApproval(VerifiedServerApproval approval) {
        return encode(Objects.requireNonNull(approval, "approval"), MAX_RECEIPT_BYTES, "server approval");
    }

    EncodedPublication encodePublication(PublicationCommand command) {
        PublicationCommand value = Objects.requireNonNull(command, "command");
        EncodedPayload changeSet = encode(value.changeSet(), MAX_DOCUMENT_BYTES, "publication change set");
        if (!changeSet.digest().equals(value.changeSetHash())) {
            throw invalid("Publication change-set hash differs from its canonical content", null);
        }
        String exactKey = RequirementPublicationKey.exact(
                value.workspaceId(), value.journeyId(), value.changeSet().changeSetId(), changeSet.digest());
        if (!exactKey.equals(value.idempotencyKey())) {
            throw new RequirementJourneyException(
                    RequirementJourneyFailureCode.INVALID_COMMAND,
                    "Publication idempotency key is not the exact J1 change-set key");
        }

        List<ChangeOperation> operations = value.changeSet().operations().stream()
                .filter(operation -> operation.action() != ChangeAction.SKIP_DUPLICATE)
                .toList();
        Set<UUID> expectedIds = operations.stream().map(ChangeOperation::candidateCaseId)
                .collect(Collectors.toSet());
        Map<UUID, TestCase> candidateById = value.candidates().stream()
                .collect(Collectors.toMap(TestCase::testCaseId, candidate -> candidate));
        if (!candidateById.keySet().containsAll(expectedIds)) {
            throw new RequirementJourneyException(
                    RequirementJourneyFailureCode.INVALID_COMMAND,
                    "Publication command is missing a publishable test case");
        }
        List<TestCase> publishedCandidates = operations.stream()
                .map(operation -> candidateById.get(operation.candidateCaseId()))
                .toList();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("schemaVersion", "j1-tms-publication-v1");
        payload.put("publicationId", value.publicationId().toString());
        payload.put("workspaceId", value.workspaceId().toString());
        payload.put("journeyId", value.journeyId().toString());
        payload.put("changeSetId", value.changeSet().changeSetId().toString());
        payload.put("changeSetHash", changeSet.digest());
        payload.put("changeSetJson", changeSet.json());
        payload.put("tenantId", value.scope().tenantId());
        payload.put("projectId", value.scope().projectId().toString());
        payload.put("sessionId", value.scope().sessionId().toString());
        payload.put("idempotencyKey", value.idempotencyKey());
        payload.put("operations", operations);
        payload.put("testCases", publishedCandidates);
        EncodedPayload encoded = encode(payload, MAX_DOCUMENT_BYTES, "TMS publication request");
        PublicationRequest request = new PublicationRequest(
                value.publicationId(), value.workspaceId(), value.journeyId(),
                value.changeSet().changeSetId(), changeSet.digest(), value.scope(),
                value.idempotencyKey(), encoded.digest(), operations, publishedCandidates);
        return new EncodedPublication(request, encoded, changeSet);
    }

    EncodedPayload encodeConfirmation(TmsServerConfirmation confirmation) {
        return encode(Objects.requireNonNull(confirmation, "confirmation"),
                MAX_RECEIPT_BYTES, "TMS server confirmation");
    }

    PublicationReceipt decodeReceipt(String confirmationJson) {
        try {
            TmsServerConfirmation confirmation = mapper.readValue(
                    Objects.requireNonNull(confirmationJson, "confirmationJson"),
                    TmsServerConfirmation.class);
            return toReceipt(confirmation);
        } catch (JsonProcessingException | IllegalArgumentException error) {
            throw invalid("Stored TMS confirmation is invalid", error);
        }
    }

    PreparedChangeSetSnapshot decodePreparedChangeSet(
            UUID expectedWorkspaceId,
            UUID expectedJourneyId,
            UUID expectedChangeSetId,
            Scope expectedScope,
            JourneyState state,
            String preparationHash,
            String preparationJson,
            String storedChangeSetHash,
            String storedChangeSetJson
    ) {
        try {
            if (!sha256(preparationJson).equals(preparationHash)
                    || !sha256(storedChangeSetJson).equals(storedChangeSetHash)) {
                throw invalid("Stored J1 prepared hashes differ from their content", null);
            }
            JsonNode payload = mapper.readTree(preparationJson);
            if (payload == null || !payload.isObject()
                    || !fieldNames(payload).equals(PREPARATION_FIELDS)
                    || !encode(mapper.convertValue(payload, PREPARATION_MAP),
                    MAX_DOCUMENT_BYTES, "stored preparation").json()
                    .equals(preparationJson)
                    || !"j1-requirement-v1".equals(payload.path("schemaVersion").asText())
                    || !JourneyState.READY_FOR_APPROVAL.name()
                    .equals(payload.path("state").asText())
                    || !expectedWorkspaceId.toString().equals(payload.path("workspaceId").asText())
                    || !expectedJourneyId.toString().equals(payload.path("journeyId").asText())
                    || !expectedChangeSetId.toString().equals(payload.path("changeSetId").asText())
                    || !expectedScope.tenantId().equals(payload.path("tenantId").asText())
                    || !expectedScope.projectId().toString().equals(payload.path("projectId").asText())
                    || !expectedScope.sessionId().toString().equals(payload.path("sessionId").asText())
                    || !storedChangeSetHash.equals(payload.path("changeSetHash").asText())
                    || !storedChangeSetJson.equals(payload.path("changeSetJson").asText())) {
                throw invalid("Stored J1 prepared coordinates or change set differ", null);
            }
            String candidatesJson = payload.path("candidatesJson").asText("");
            if (candidatesJson.isBlank()) {
                throw invalid("Stored J1 prepared candidates are missing", null);
            }
            ChangeSet changeSet = mapper.readValue(storedChangeSetJson, ChangeSet.class);
            List<TestCase> candidates = List.copyOf(mapper.readValue(candidatesJson, TEST_CASES));
            EncodedPayload exactChange = encode(changeSet, MAX_DOCUMENT_BYTES, "stored change set");
            EncodedPayload exactCandidates = encode(candidates, MAX_DOCUMENT_BYTES, "stored candidates");
            if (!exactChange.json().equals(storedChangeSetJson)
                    || !exactChange.digest().equals(storedChangeSetHash)
                    || !exactCandidates.json().equals(candidatesJson)
                    || !changeSet.changeSetId().equals(expectedChangeSetId)) {
                throw invalid("Stored J1 prepared typed content is not canonical", null);
            }
            return new PreparedChangeSetSnapshot(
                    expectedJourneyId, expectedWorkspaceId,
                    payload.path("requestKey").asText(), expectedScope, state,
                    preparationHash, changeSet, storedChangeSetHash,
                    candidates, exactCandidates.digest());
        } catch (RequirementJourneyException error) {
            throw error;
        } catch (Exception error) {
            throw invalid("Stored J1 prepared snapshot is invalid", error);
        }
    }

    private Set<String> fieldNames(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        node.fieldNames().forEachRemaining(result::add);
        return result;
    }

    PublicationReceipt toReceipt(TmsServerConfirmation confirmation) {
        TmsServerConfirmation value = Objects.requireNonNull(confirmation, "confirmation");
        return new PublicationReceipt(
                value.receiptId(), value.publicationId(), value.journeyId(), value.changeSetId(),
                value.idempotencyKey(), value.requestHash(), value.serverId(), value.serverReceiptId(),
                value.publishedCases(), value.confirmedAt());
    }

    private EncodedPayload encode(Object value, int maxBytes, String description) {
        try {
            String json = mapper.writeValueAsString(Objects.requireNonNull(value, description));
            int bytes = json.getBytes(StandardCharsets.UTF_8).length;
            if (bytes > maxBytes) {
                throw new IllegalArgumentException(description + " exceeds " + maxBytes + " UTF-8 bytes");
            }
            return new EncodedPayload(json, sha256(json));
        } catch (JsonProcessingException | IllegalArgumentException error) {
            throw invalid(description + " cannot be encoded canonically", error);
        }
    }

    private String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private RequirementJourneyException invalid(String message, Throwable cause) {
        return new RequirementJourneyException(
                RequirementJourneyFailureCode.INVALID_COMMAND, message, cause);
    }

    record EncodedPayload(String json, String digest) {
        EncodedPayload {
            json = Objects.requireNonNull(json, "json");
            digest = Objects.requireNonNull(digest, "digest");
        }

        static EncodedPayload empty() {
            return new EncodedPayload("", "");
        }
    }

    record EncodedPreparation(
            EncodedPayload payload,
            EncodedPayload requirement,
            EncodedPayload risks,
            EncodedPayload plan,
            EncodedPayload candidates,
            EncodedPayload duplicateScan,
            EncodedPayload qualityReviews,
            EncodedPayload changeSet
    ) {
    }

    record EncodedPublication(
            PublicationRequest request,
            EncodedPayload payload,
            EncodedPayload changeSet
    ) {
    }
}
