package com.svedentsov.qa.schedule.entity;

import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.RetryStrategy;
import com.svedentsov.qa.schedule.model.ScheduleMappingLevel;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import com.svedentsov.qa.schedule.model.ScheduleValidationStatus;
import com.svedentsov.qa.schedule.model.ScheduledExecutionMode;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

@Table("scheduled_jobs")
public class ScheduledJob {

    @Id
    private Long id;
    private String name;
    private String description;
    private JobTriggerType triggerType;
    private String cronExpression;
    private Long intervalMs;
    private Instant executeAt;
    private String timeZone;
    private Instant nextExecutionAt;
    private String handlerClass;
    private String parameters;
    private ScheduledExecutionMode executionMode;
    private String deterministicHandlerClass;
    private String deterministicParameters;
    private String gateHandlerClass;
    private String gateParameters;
    private JobStatus status;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant lastExecutionAt;
    private Long retryCount;
    private Long maxRetries;
    private RetryStrategy retryStrategy;
    private Long retryInitialDelayMs;
    private Double retryMultiplier;
    private Long retryMaxDelayMs;
    private String retryDelaySequence;
    private Long timeoutMs;
    private boolean enabled;
    private UUID projectId;
    private String pipelineName;
    private ScheduleTargetType targetType;
    private String targetName;
    private ScheduleMappingLevel mappingLevel;
    private String owner;
    private String parameterSchemaId;
    private Instant lastValidationAt;
    private ScheduleValidationStatus lastValidationStatus;
    private String lastValidationMessage;

    public ScheduledJob() {
    }

    // Getters and Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public JobTriggerType getTriggerType() { return triggerType; }
    public void setTriggerType(JobTriggerType triggerType) { this.triggerType = triggerType; }
    public String getCronExpression() { return cronExpression; }
    public void setCronExpression(String cronExpression) { this.cronExpression = cronExpression; }
    public Long getIntervalMs() { return intervalMs; }
    public void setIntervalMs(Long intervalMs) { this.intervalMs = intervalMs; }
    public Instant getExecuteAt() { return executeAt; }
    public void setExecuteAt(Instant executeAt) { this.executeAt = executeAt; }
    public String getTimeZone() { return timeZone; }
    public void setTimeZone(String timeZone) { this.timeZone = timeZone; }
    public Instant getNextExecutionAt() { return nextExecutionAt; }
    public void setNextExecutionAt(Instant nextExecutionAt) { this.nextExecutionAt = nextExecutionAt; }
    public String getHandlerClass() { return handlerClass; }
    public void setHandlerClass(String handlerClass) { this.handlerClass = handlerClass; }
    public String getParameters() { return parameters; }
    public void setParameters(String parameters) { this.parameters = parameters; }
    public ScheduledExecutionMode getExecutionMode() { return executionMode; }
    public void setExecutionMode(ScheduledExecutionMode executionMode) { this.executionMode = executionMode; }
    public String getDeterministicHandlerClass() { return deterministicHandlerClass; }
    public void setDeterministicHandlerClass(String deterministicHandlerClass) { this.deterministicHandlerClass = deterministicHandlerClass; }
    public String getDeterministicParameters() { return deterministicParameters; }
    public void setDeterministicParameters(String deterministicParameters) { this.deterministicParameters = deterministicParameters; }
    public String getGateHandlerClass() { return gateHandlerClass; }
    public void setGateHandlerClass(String gateHandlerClass) { this.gateHandlerClass = gateHandlerClass; }
    public String getGateParameters() { return gateParameters; }
    public void setGateParameters(String gateParameters) { this.gateParameters = gateParameters; }
    public JobStatus getStatus() { return status; }
    public void setStatus(JobStatus status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public Instant getLastExecutionAt() { return lastExecutionAt; }
    public void setLastExecutionAt(Instant lastExecutionAt) { this.lastExecutionAt = lastExecutionAt; }
    public Long getRetryCount() { return retryCount; }
    public void setRetryCount(Long retryCount) { this.retryCount = retryCount; }
    public Long getMaxRetries() { return maxRetries; }
    public void setMaxRetries(Long maxRetries) { this.maxRetries = maxRetries; }
    public RetryStrategy getRetryStrategy() { return retryStrategy; }
    public void setRetryStrategy(RetryStrategy retryStrategy) { this.retryStrategy = retryStrategy; }
    public Long getRetryInitialDelayMs() { return retryInitialDelayMs; }
    public void setRetryInitialDelayMs(Long retryInitialDelayMs) { this.retryInitialDelayMs = retryInitialDelayMs; }
    public Double getRetryMultiplier() { return retryMultiplier; }
    public void setRetryMultiplier(Double retryMultiplier) { this.retryMultiplier = retryMultiplier; }
    public Long getRetryMaxDelayMs() { return retryMaxDelayMs; }
    public void setRetryMaxDelayMs(Long retryMaxDelayMs) { this.retryMaxDelayMs = retryMaxDelayMs; }
    public String getRetryDelaySequence() { return retryDelaySequence; }
    public void setRetryDelaySequence(String retryDelaySequence) { this.retryDelaySequence = retryDelaySequence; }
    public Long getTimeoutMs() { return timeoutMs; }
    public void setTimeoutMs(Long timeoutMs) { this.timeoutMs = timeoutMs; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public String getPipelineName() { return pipelineName; }
    public void setPipelineName(String pipelineName) { this.pipelineName = pipelineName; }
    public ScheduleTargetType getTargetType() { return targetType; }
    public void setTargetType(ScheduleTargetType targetType) { this.targetType = targetType; }
    public String getTargetName() { return targetName; }
    public void setTargetName(String targetName) { this.targetName = targetName; }
    public ScheduleMappingLevel getMappingLevel() { return mappingLevel; }
    public void setMappingLevel(ScheduleMappingLevel mappingLevel) { this.mappingLevel = mappingLevel; }
    public String getOwner() { return owner; }
    public void setOwner(String owner) { this.owner = owner; }
    public String getParameterSchemaId() { return parameterSchemaId; }
    public void setParameterSchemaId(String parameterSchemaId) { this.parameterSchemaId = parameterSchemaId; }
    public Instant getLastValidationAt() { return lastValidationAt; }
    public void setLastValidationAt(Instant lastValidationAt) { this.lastValidationAt = lastValidationAt; }
    public ScheduleValidationStatus getLastValidationStatus() { return lastValidationStatus; }
    public void setLastValidationStatus(ScheduleValidationStatus lastValidationStatus) { this.lastValidationStatus = lastValidationStatus; }
    public String getLastValidationMessage() { return lastValidationMessage; }
    public void setLastValidationMessage(String lastValidationMessage) { this.lastValidationMessage = lastValidationMessage; }
}
