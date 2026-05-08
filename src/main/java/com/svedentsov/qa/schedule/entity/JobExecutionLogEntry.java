package com.svedentsov.qa.schedule.entity;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;

@Table("job_execution_logs")
public class JobExecutionLogEntry {

    @Id
    private Long id;
    private Long jobExecutionId;
    private Instant timestamp;
    private String level;
    private String message;
    private String source;
    private Long sequenceNumber;

    public JobExecutionLogEntry() {
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getJobExecutionId() { return jobExecutionId; }
    public void setJobExecutionId(Long jobExecutionId) { this.jobExecutionId = jobExecutionId; }
    public Instant getTimestamp() { return timestamp; }
    public void setTimestamp(Instant timestamp) { this.timestamp = timestamp; }
    public String getLevel() { return level; }
    public void setLevel(String level) { this.level = level; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public Long getSequenceNumber() { return sequenceNumber; }
    public void setSequenceNumber(Long sequenceNumber) { this.sequenceNumber = sequenceNumber; }
}
