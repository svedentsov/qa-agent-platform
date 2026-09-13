package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenReviewPacketPort.*;

/** Exact membership is part of the provider's output schema, not repaired after a response. */
@Component
public final class PushGoldenReviewPacketProtocol {
    private final ObjectMapper mapper;
    private final PushEvaluatorQualityCanonicalizer canonical;

    public PushGoldenReviewPacketProtocol(ObjectMapper mapper) {
        this.mapper = mapper;
        this.canonical = new PushEvaluatorQualityCanonicalizer(mapper);
    }

    public JsonNode responseSchema(List<Member> members) {
        validateMembers(members);
        ObjectNode root = mapper.createObjectNode().put("type", "object").put("additionalProperties", false);
        root.putArray("required").add("decisions");
        ObjectNode decisions = root.putObject("properties").putObject("decisions")
            .put("type", "array").put("minItems", members.size()).put("maxItems", members.size());
        ObjectNode item = decisions.putObject("items").put("type", "object").put("additionalProperties", false);
        item.putArray("required").add("caseId").add("label").add("rationale");
        ObjectNode properties = item.putObject("properties");
        ArrayNode cases = properties.putObject("caseId").put("type", "string").putArray("enum");
        properties.putObject("label").put("type", "string").putArray("enum").add("PASS").add("FAIL");
        // Keep <=2,000 code points and a non-whitespace character as strict
        // server-side JSON Schema predicates. Direct maxLength/unanchored \\S
        // cannot be compiled reliably by Ollama's GBNF converter.
        var invalidRationale=properties.putObject("rationale").put("type", "string").put("minLength", 1)
            .putObject("not").putArray("anyOf");
        invalidRationale.addObject().put("type","string").put("minLength",2001);
        invalidRationale.addObject().put("type","string").put("pattern","^\\s*$");
        ArrayNode requiredCases = decisions.putArray("allOf");
        for (Member member : members) {
            cases.add(member.caseId());
            ObjectNode contains = requiredCases.addObject().putObject("contains").put("type", "object");
            contains.putArray("required").add("caseId");
            contains.putObject("properties").putObject("caseId").put("const", member.caseId());
        }
        return root;
    }

    public void validate(PreparedReview review) {
        validateMembers(review.members());
        var binding = review.request().binding();
        JsonNode body = PushGoldenInferenceProtocol.parse(review.request().body());
        if (review.waveId() == null || review.initiatedByUserId() == null
            || !Set.of("REVIEWER_A", "REVIEWER_B", "ADJUDICATOR").contains(binding.role())
            || !("ADJUDICATOR".equals(binding.role()) ? "ADJUDICATION" : "ANNOTATION").equals(binding.stage())
            || !body.path("format").equals(responseSchema(review.members()))) {
            throw invalid("GOLDEN_REVIEW_PACKET_CONTRACT_INVALID");
        }
        var verified = new PushGoldenInferenceProtocol().prepare(binding, review.request().settings(),
            body.path("messages").path(1).path("content").asText(), responseSchema(review.members()));
        if (!verified.operationId().equals(review.request().operationId())
            || !verified.fingerprint().equals(review.request().fingerprint())
            || !verified.bodySha256().equals(review.request().bodySha256())
            || !java.util.Arrays.equals(verified.body(), review.request().body()))
            throw invalid("GOLDEN_REVIEW_PACKET_REQUEST_INVALID");
    }

    public UUID packetId(PreparedReview review) {
        var binding = review.request().binding();
        return PushStableIds.forFact(binding.programId(), "native-golden-review-packet",
            binding.goldenDatasetId() + ":" + review.waveId() + ":" + binding.role() + ":" + binding.packetKey());
    }

    public String contextHash(PreparedReview review) {
        var binding = review.request().binding();
        return canonical.sha256(Map.of("waveId", review.waveId(), "initiatedBy", review.initiatedByUserId(),
            "members", review.members(), "settings", review.request().settings(), "requestBodyHash", review.request().bodySha256(),
            "binding", new PushGoldenInferencePort.Binding(binding.projectId(), binding.programId(), binding.goldenDatasetId(),
                binding.evaluatorCode(), binding.evaluatorVersionId(), binding.stage(), binding.role(), binding.packetKey(), 1,
                binding.principalGrantId(), binding.authorityManifestHash(), binding.referencesHash())));
    }

    private static void validateMembers(List<Member> members) {
        if (members == null || members.isEmpty() || members.size() > 100
            || members.stream().anyMatch(value -> value == null || value.assignmentId() == null || value.unitId() == null
                || value.caseId() == null || !value.caseId().matches("case_[0-9a-f]{32}")
                || value.inputHash() == null || !value.inputHash().matches("[0-9a-f]{64}"))
            || members.stream().map(Member::assignmentId).distinct().count() != members.size()
            || members.stream().map(Member::unitId).distinct().count() != members.size()
            || members.stream().map(Member::caseId).distinct().count() != members.size()) {
            throw invalid("GOLDEN_REVIEW_PACKET_MEMBERS_INVALID");
        }
        for (int i = 0; i < members.size(); i++) if (members.get(i).ordinal() != i + 1)
            throw invalid("GOLDEN_REVIEW_PACKET_ORDER_INVALID");
    }

    private static PushQualityFailure invalid(String code) { return new PushQualityFailure(CONFLICT, code); }
}
