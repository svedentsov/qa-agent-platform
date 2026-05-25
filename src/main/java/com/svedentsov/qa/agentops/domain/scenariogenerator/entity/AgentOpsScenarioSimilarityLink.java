package com.svedentsov.qa.agentops.domain.scenariogenerator.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_scenario_similarity_links")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsScenarioSimilarityLink {

    @Id
    private UUID id;

    @Column("scenario_id")
    private UUID scenarioId;

    @Column("similar_scenario_id")
    private UUID similarScenarioId;

    @Column("similar_package_scenario_id")
    private UUID similarPackageScenarioId;

    @Column("similarity_score")
    private BigDecimal similarityScore;

    @Column("reason")
    private String reason;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;
}
