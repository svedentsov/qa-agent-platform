package com.svedentsov.qa.schedule.entity;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;

@Table("scheduled_job_resource_requirements")
public class ScheduledJobResourceRequirement {

    @Id
    private Long id;
    private Long scheduledJobId;
    private String resourceCode;
    private Integer requiredUnits;
    private String usageMode;
    private String notes;
    private Instant createdAt;
    private Instant updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getScheduledJobId() { return scheduledJobId; }
    public void setScheduledJobId(Long scheduledJobId) { this.scheduledJobId = scheduledJobId; }
    public String getResourceCode() { return resourceCode; }
    public void setResourceCode(String resourceCode) { this.resourceCode = resourceCode; }
    public Integer getRequiredUnits() { return requiredUnits; }
    public void setRequiredUnits(Integer requiredUnits) { this.requiredUnits = requiredUnits; }
    public String getUsageMode() { return usageMode; }
    public void setUsageMode(String usageMode) { this.usageMode = usageMode; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
