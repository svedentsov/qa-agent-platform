package com.svedentsov.qa.agentops.domain.metriccatalog.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_metric_domain_links")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsMetricDomainLink {

    @Id
    private UUID id;

    @Column("metric_id")
    private UUID metricId;

    @Column("domain_code")
    private String domainCode;

    @Column("domain_name")
    private String domainName;

    @Column("created_at")
    private OffsetDateTime createdAt;
}
