package com.svedentsov.qa.agentops.domain.rawsignal.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Table("agentops_raw_signal_metric_links")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentOpsRawSignalMetricLink {

    @Id
    private UUID id;

    @Column("signal_id")
    private UUID signalId;

    @Column("metric_id")
    private UUID metricId;

    @Column("role")
    private String role;

    @Column("confidence")
    private BigDecimal confidence;

    @Column("created_at")
    private OffsetDateTime createdAt;
}
