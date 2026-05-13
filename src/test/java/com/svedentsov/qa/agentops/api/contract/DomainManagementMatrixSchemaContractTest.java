package com.svedentsov.qa.agentops.api.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.DomainManagementMatrixResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DomainManagementMatrixSchemaContractTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void shouldExposeDomainManagementMatrixShapeWithoutImportExportFields() {
        UUID domainId = UUID.fromString("20000000-0000-0000-0000-000000000001");
        UUID profileId = UUID.fromString("30000000-0000-0000-0000-000000000001");
        UUID versionId = UUID.fromString("30000000-0000-0000-0000-000000000003");
        UUID groupId = UUID.fromString("40000000-0000-0000-0000-000000000001");
        UUID ruleId = UUID.fromString("50000000-0000-0000-0000-000000000001");

        DomainManagementMatrixResponse response = DomainManagementMatrixResponse.builder()
                .metricGroups(List.of(DomainManagementMatrixResponse.MetricGroupColumnDto.builder()
                        .groupId(groupId)
                        .groupCode("correctness")
                        .groupName("Корректность")
                        .metricCount(3)
                        .build()))
                .domains(List.of(DomainManagementMatrixResponse.DomainRowDto.builder()
                        .domainId(domainId)
                        .domainCode("customer-support")
                        .domainName("Клиентская поддержка")
                        .profileId(profileId)
                        .profileName("Качество поддержки")
                        .profileStatus("draft")
                        .modelVersionId(versionId)
                        .agentCount(12)
                        .conflictCount(0)
                        .totalWeightPercent(BigDecimal.valueOf(100))
                        .cells(List.of(DomainManagementMatrixResponse.DomainCellDto.builder()
                                .groupId(groupId)
                                .groupCode("correctness")
                                .status("assigned")
                                .statusLabel("Назначено")
                                .statusReason("Группа полностью включена в профиль домена.")
                                .statusDetails(List.of("3/3 метрик включено.", "Вес группы: 60%."))
                                .partialReasons(List.of())
                                .weightPercent(BigDecimal.valueOf(60))
                                .includedMetricCount(3)
                                .totalMetricCount(3)
                                .hardGate(false)
                                .conflictCodes(List.of())
                                .tooltip("Назначено")
                                .build()))
                        .build()))
                .selectedDomainCode("customer-support")
                .selectedProfileId(profileId)
                .selectedEnvironment("stage")
                .selectedDomain(DomainManagementMatrixResponse.SelectedDomainDto.builder()
                        .domainCode("customer-support")
                        .domainName("Клиентская поддержка")
                        .profileId(profileId)
                        .modelVersionId(versionId)
                        .environment("stage")
                        .editable(true)
                        .build())
                .environments(List.of("stage"))
                .inspector(DomainManagementMatrixResponse.DomainInspectorDto.builder()
                        .domain(DomainManagementMatrixResponse.DomainDto.builder()
                                .id(domainId)
                                .code("customer-support")
                                .name("Клиентская поддержка")
                                .sortOrder(10)
                                .status("active")
                                .build())
                        .profile(DomainManagementMatrixResponse.ProfileDto.builder()
                                .id(profileId)
                                .name("Качество поддержки")
                                .status("draft")
                                .profileCode("support_quality")
                                .draftVersionId(versionId)
                                .selectedVersionId(versionId)
                                .overrideCount(1)
                                .conflictCount(0)
                                .build())
                        .formula(DomainManagementMatrixResponse.FormulaDto.builder()
                                .expression("0.6 x Корректность")
                                .totalWeightPercent(BigDecimal.valueOf(100))
                                .balanced(true)
                                .build())
                        .thresholds(DomainManagementMatrixResponse.ThresholdsDto.builder()
                                .fail(BigDecimal.valueOf(70))
                                .warn(BigDecimal.valueOf(85))
                                .pass(BigDecimal.valueOf(95))
                                .target(BigDecimal.valueOf(97))
                                .excellent(BigDecimal.valueOf(99))
                                .build())
                        .hardGates(List.of(DomainManagementMatrixResponse.HardGateDto.builder()
                                .scope("group")
                                .ruleId(ruleId)
                                .code("correctness")
                                .name("Корректность")
                                .status("passed")
                                .actualValue(BigDecimal.valueOf(96))
                                .thresholdLabel(">= 70")
                                .build()))
                        .affectedAgents(List.of(DomainManagementMatrixResponse.AffectedAgentDto.builder()
                                .name("Копилот поддержки")
                                .level("L3")
                                .status("evaluated")
                                .lastScore(BigDecimal.valueOf(91))
                                .lastCalculatedAt(OffsetDateTime.parse("2026-05-13T10:00:00Z"))
                                .build()))
                        .supportedAgentTypes(List.of(DomainManagementMatrixResponse.SupportedAgentTypeDto.builder()
                                .name("Копилот поддержки")
                                .level("L3")
                                .supported(true)
                                .build()))
                        .environmentOverrides(List.of(DomainManagementMatrixResponse.EnvironmentOverrideDto.builder()
                                .environment("stage")
                                .ruleId(ruleId)
                                .ruleKind("group")
                                .weightPercent(BigDecimal.valueOf(70))
                                .updatedAt(OffsetDateTime.parse("2026-05-13T10:00:00Z"))
                                .build()))
                        .conflicts(List.of(DomainManagementMatrixResponse.ConflictDto.builder()
                                .code("GROUP_WEIGHT_SUM")
                                .severity("high")
                                .title("Сумма весов")
                                .message("Сумма весов не равна 100%")
                                .ruleKind("group")
                                .ruleId(ruleId)
                                .affectedEntityName("Корректность")
                                .suggestedFix("Нормализуйте веса до 100%.")
                                .build()))
                        .auditHighlights(List.of("создано"))
                        .editable(true)
                        .build())
                .summary(DomainManagementMatrixResponse.MatrixSummaryDto.builder()
                        .domainCount(1)
                        .groupCount(1)
                        .assignedCount(1)
                        .partialCount(0)
                        .notAssignedCount(0)
                        .conflictCount(0)
                        .domainsWithConflictsCount(0)
                        .partialDomainsCount(0)
                        .domainsWithoutProfileCount(0)
                        .build())
                .build();

        JsonNode json = objectMapper.valueToTree(response);

        assertTrue(json.get("metricGroups").isArray());
        assertTrue(json.get("domains").get(0).get("cells").get(0).hasNonNull("status"));
        assertTrue(json.get("domains").get(0).get("cells").get(0).hasNonNull("statusLabel"));
        assertTrue(json.get("domains").get(0).get("cells").get(0).hasNonNull("statusReason"));
        assertTrue(json.get("domains").get(0).get("cells").get(0).get("statusDetails").isArray());
        assertTrue(json.get("selectedDomain").hasNonNull("modelVersionId"));
        assertTrue(json.get("inspector").get("formula").hasNonNull("expression"));
        assertTrue(json.get("inspector").get("thresholds").has("pass"));
        assertTrue(json.get("inspector").get("thresholds").has("target"));
        assertTrue(json.get("inspector").get("thresholds").has("excellent"));
        assertTrue(json.get("inspector").get("hardGates").get(0).has("actualValue"));
        assertTrue(json.get("inspector").get("affectedAgents").get(0).hasNonNull("name"));
        assertTrue(json.get("inspector").get("supportedAgentTypes").isArray());
        assertTrue(json.get("inspector").get("environmentOverrides").get(0).hasNonNull("ruleKind"));
        assertTrue(json.get("inspector").get("conflicts").get(0).hasNonNull("suggestedFix"));
        assertTrue(json.get("summary").hasNonNull("domainCount"));
        assertTrue(json.get("summary").hasNonNull("domainsWithConflictsCount"));
        assertFalse(json.toString().contains("export"));
        assertFalse(json.toString().contains("import"));
    }
}
