package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class J1RequirementContextApiDtosTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void acceptsSelectionWithoutArtifactOrReceiptIdentifiers() throws Exception {
        var request = J1RequirementContextApiDtos.create(mapper.readTree("""
                {
                  "source": {
                    "kind": "APPROVED_REQUIREMENT",
                    "requirementId": "10000000-0000-0000-0000-000000000001"
                  },
                  "idempotencyKey": "j1-approved-1"
                }
                """));

        assertThat(request.source())
                .isInstanceOf(J1RequirementContextApiDtos.ApprovedSource.class);
        assertThat(request.idempotencyKey()).isEqualTo("j1-approved-1");
    }

    @Test
    void acceptsOnlyPlainManualRequirementFields() throws Exception {
        var request = J1RequirementContextApiDtos.create(mapper.readTree("""
                {
                  "source": {
                    "kind": "MANUAL_INPUT",
                    "title": "Вход пользователя",
                    "statement": "Пользователь может войти с действующими данными.",
                    "acceptanceCriteria": [
                      {"statement":"Верные данные открывают кабинет","verifiable":true},
                      {"statement":"Неверные данные показывают ошибку","verifiable":true}
                    ],
                    "businessRules": ["После пяти ошибок вход временно блокируется"],
                    "openQuestions": ["Как долго действует блокировка?"],
                    "sourceReferences": ["Описание задачи QA-42"]
                  },
                  "idempotencyKey": "j1-manual-1"
                }
                """));

        var manual = (J1RequirementContextApiDtos.ManualSource) request.source();
        assertThat(manual.draft().acceptanceCriteria()).hasSize(2);
        assertThat(manual.draft().businessRules())
                .containsExactly("После пяти ошибок вход временно блокируется");
    }

    @Test
    void refusesClientOwnedScopeActorArtifactAndReceipt() throws Exception {
        assertThatThrownBy(() -> J1RequirementContextApiDtos.create(mapper.readTree("""
                {
                  "source": {
                    "kind": "APPROVED_REQUIREMENT",
                    "requirementId": "10000000-0000-0000-0000-000000000001"
                  },
                  "idempotencyKey": "j1-approved-2",
                  "artifactId": "20000000-0000-0000-0000-000000000001",
                  "receiptId": "30000000-0000-0000-0000-000000000001",
                  "tenantId": "other-tenant",
                  "createdBy": "other-user"
                }
                """)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("J1_REQUIREMENT_CAPTURE_REQUEST_INVALID");
    }

    @Test
    void refusesManualCriterionIdentifierBecauseServerAssignsIt() throws Exception {
        assertThatThrownBy(() -> J1RequirementContextApiDtos.create(mapper.readTree("""
                {
                  "source": {
                    "kind": "MANUAL_INPUT",
                    "title": "Вход",
                    "statement": "Проверить вход.",
                    "acceptanceCriteria": [
                      {"criterionId":"подмена","statement":"Вход выполнен","verifiable":true}
                    ],
                    "businessRules": [],
                    "openQuestions": [],
                    "sourceReferences": []
                  },
                  "idempotencyKey": "j1-manual-2"
                }
                """)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("J1_MANUAL_ACCEPTANCE_CRITERION_INVALID");
    }

    @Test
    void refusesDuplicateManualListsAndUnsupportedSourceKind() throws Exception {
        assertThatThrownBy(() -> J1RequirementContextApiDtos.create(mapper.readTree("""
                {
                  "source": {
                    "kind": "MANUAL_INPUT",
                    "title": "Вход",
                    "statement": "Проверить вход.",
                    "acceptanceCriteria": [],
                    "businessRules": ["Правило", "Правило"],
                    "openQuestions": [],
                    "sourceReferences": []
                  },
                  "idempotencyKey": "j1-manual-3"
                }
                """)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("J1_MANUAL_BUSINESSRULES_INVALID");

        assertThatThrownBy(() -> J1RequirementContextApiDtos.create(mapper.readTree("""
                {
                  "source": {"kind": "ARTIFACT", "requirementId": "x"},
                  "idempotencyKey": "j1-invalid-kind"
                }
                """)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("J1_REQUIREMENT_SOURCE_KIND_INVALID");
    }
}
