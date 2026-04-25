package com.svedentsov.qa.agentops.domain.metriccatalog.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_metric_groups")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsMetricGroup {

    @Id
    private UUID id;

    @Column("code")
    private String code;

    @Column("name")
    private String name;

    @Column("display_name_ru")
    private String displayNameRu;

    @Column("display_name_en")
    private String displayNameEn;

    @Column("description")
    private String description;

    @Column("parent_group_id")
    private UUID parentGroupId;

    @Column("sort_order")
    private int sortOrder;

    @Column("color")
    private String color;

    @Column("icon")
    private String icon;

    @Builder.Default
    @Column("is_active")
    private boolean active = true;

    @Column("metric_count_cache")
    private Integer metricCountCache;

    @Column("risk_weight")
    private BigDecimal riskWeight;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
