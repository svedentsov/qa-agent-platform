package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.AcceptanceCriterion;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.Requirement;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class J1RequirementContextCodecTest {

    private final J1RequirementContextCodec codec =
            new J1RequirementContextCodec(new ObjectMapper().findAndRegisterModules());

    @Test
    void canonicalRoundTripKeepsStrictRequirement() {
        Requirement requirement = requirement();

        var first = codec.encode(requirement);
        var second = codec.encode(requirement);
        var decoded = codec.decode(first.payloadJson(), first.payloadHash());

        assertThat(second).isEqualTo(first);
        assertThat(decoded).isEqualTo(first);
        assertThat(first.payloadJson()).contains("qa-context-requirement-snapshot-v1");
    }

    @Test
    void refusesDifferentHashExtraFieldsAndNonCanonicalText() throws Exception {
        var canonical = codec.encode(requirement());

        assertThatThrownBy(() -> codec.decode(canonical.payloadJson(), "f".repeat(64)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("J1_REQUIREMENT_CAPTURE_HASH_MISMATCH");

        ObjectMapper mapper = new ObjectMapper();
        var root = mapper.readTree(canonical.payloadJson());
        ((com.fasterxml.jackson.databind.node.ObjectNode) root).put("artifactId", UUID.randomUUID().toString());
        String extra = mapper.writeValueAsString(root);
        String extraHash = java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256")
                        .digest(extra.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertThatThrownBy(() -> codec.decode(extra, extraHash))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("J1_REQUIREMENT_CAPTURE_SHAPE_INVALID");

        String reordered = "{\"schemaVersion\":\"qa-context-requirement-snapshot-v1\",\"requirement\":"
                + mapper.writeValueAsString(requirement()) + "}";
        String reorderedHash = java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256")
                        .digest(reordered.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        if (!reordered.equals(canonical.payloadJson())) {
            assertThatThrownBy(() -> codec.decode(reordered, reorderedHash))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("J1_REQUIREMENT_CAPTURE_NOT_CANONICAL");
        }
    }

    @Test
    void marksApprovedRequirementWithoutNormalizedCriteriaAsUnavailable() {
        UUID requirementId = UUID.randomUUID();

        var missing = codec.approvedMetadata(
                null, requirementId, "Вход", "Проверить вход", "");
        var valid = codec.approvedMetadata("""
                {
                  "schemaVersion":"j1-approved-requirement-metadata-v1",
                  "acceptanceCriteria":[
                    {"criterionId":"AC-1","statement":"Вход выполнен","verifiable":true}
                  ],
                  "businessRules":[],
                  "openQuestions":[],
                  "sourceReferences":["Описание QA-42"]
                }
                """, requirementId, "Вход", "Проверить вход", "Источник TMS");

        assertThat(missing.canUse()).isFalse();
        assertThat(missing.unavailableReason()).contains("критерии приёмки");
        assertThat(valid.canUse()).isTrue();
        assertThat(valid.acceptanceCriteria()).hasSize(1);
        assertThat(valid.sourceReferences()).containsExactly(
                "tms-requirement:" + requirementId, "Источник TMS", "Описание QA-42");
    }

    private Requirement requirement() {
        return new Requirement(
                UUID.fromString("10000000-0000-0000-0000-000000000405"),
                "Вход пользователя",
                "Пользователь может войти с действующими данными.",
                List.of(new AcceptanceCriterion(
                        "AC-001", "Верные данные открывают кабинет", true)),
                List.of("После пяти ошибок вход блокируется"),
                List.of("Как долго действует блокировка?"),
                List.of("Описание задачи QA-42"));
    }
}
