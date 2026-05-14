package com.svedentsov.qa.schedule.entity;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;

@Table("schedule_resource_pools")
public class ScheduleResourcePool {

    @Id
    private Long id;
    private String code;
    private String name;
    private String type;
    private Integer capacityUnits;
    private Double warningThresholdPercent;
    private Double criticalThresholdPercent;
    private boolean enabled;
    private Instant createdAt;
    private Instant updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public Integer getCapacityUnits() { return capacityUnits; }
    public void setCapacityUnits(Integer capacityUnits) { this.capacityUnits = capacityUnits; }
    public Double getWarningThresholdPercent() { return warningThresholdPercent; }
    public void setWarningThresholdPercent(Double warningThresholdPercent) { this.warningThresholdPercent = warningThresholdPercent; }
    public Double getCriticalThresholdPercent() { return criticalThresholdPercent; }
    public void setCriticalThresholdPercent(Double criticalThresholdPercent) { this.criticalThresholdPercent = criticalThresholdPercent; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
