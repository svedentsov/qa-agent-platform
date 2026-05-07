package com.svedentsov.qa.schedule.entity;

import com.svedentsov.qa.schedule.model.JobStatus;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;

@Table("job_executions")
public class JobExecution {

    @Id
    private Long id;
    private Long scheduledJobId;
    private JobStatus status;
    private Instant startedAt;
    private Instant finishedAt;
    private Long durationMs;
    private String errorMessage;
    private String resultData;
    private Instant scheduledAt;
    private Long queueDelayMs;
    private Long retryAttempts;
    private Boolean timedOut;
    private String failureType;
    private String handlerClass;
    private String triggerSource;
    private Double cost;

    public JobExecution() {
    }

    // Getters and Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getScheduledJobId() { return scheduledJobId; }
    public void setScheduledJobId(Long scheduledJobId) { this.scheduledJobId = scheduledJobId; }
    public JobStatus getStatus() { return status; }
    public void setStatus(JobStatus status) { this.status = status; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public void setFinishedAt(Instant finishedAt) { this.finishedAt = finishedAt; }
    public Long getDurationMs() { return durationMs; }
    public void setDurationMs(Long durationMs) { this.durationMs = durationMs; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public String getResultData() { return resultData; }
    public void setResultData(String resultData) { this.resultData = resultData; }
    public Instant getScheduledAt() { return scheduledAt; }
    public void setScheduledAt(Instant scheduledAt) { this.scheduledAt = scheduledAt; }
    public Long getQueueDelayMs() { return queueDelayMs; }
    public void setQueueDelayMs(Long queueDelayMs) { this.queueDelayMs = queueDelayMs; }
    public Long getRetryAttempts() { return retryAttempts; }
    public void setRetryAttempts(Long retryAttempts) { this.retryAttempts = retryAttempts; }
    public Boolean getTimedOut() { return timedOut; }
    public void setTimedOut(Boolean timedOut) { this.timedOut = timedOut; }
    public String getFailureType() { return failureType; }
    public void setFailureType(String failureType) { this.failureType = failureType; }
    public String getHandlerClass() { return handlerClass; }
    public void setHandlerClass(String handlerClass) { this.handlerClass = handlerClass; }
    public String getTriggerSource() { return triggerSource; }
    public void setTriggerSource(String triggerSource) { this.triggerSource = triggerSource; }
    public Double getCost() { return cost; }
    public void setCost(Double cost) { this.cost = cost; }
}
