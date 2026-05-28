package com.svedentsov.qa.aiagenttesting.domain.catalog.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_testbench_scenario_approval_check_items")
public class ScenarioApprovalCheckItem {

    @Id
    private UUID id;
    private UUID scenarioId;
    private String itemCode;
    private String label;
    private Boolean required;
    private Boolean checked;
    private String checkedBy;
    private OffsetDateTime checkedAt;
    private Integer sortOrder;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
