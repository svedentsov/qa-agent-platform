package com.example.ragollama.tms.domain.testrun.entity;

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
@Table("test_execution_logs")
public class TestExecutionLog {

    @Id
    private UUID id;

    private UUID testCaseId;
    private UUID projectId;

    // Execution details
    private String executionId;
    private String cicdProvider;
    private String pipelineName;
    private String runUrl;

    // Timing
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;
    private Long durationMs;

    // Status
    private String status; // RUNNING, PASSED, FAILED, SKIPPED, ERROR
    private Integer exitCode;

    // Results
    private Integer totalTests;
    private Integer passedTests;
    private Integer failedTests;
    private Integer skippedTests;

    // Error info
    private String errorMessage;
    private String stackTrace;

    // Agent who triggered
    private String triggeredByAgent;

    private OffsetDateTime createdAt;

    public enum Status {
        RUNNING,
        PASSED,
        FAILED,
        SKIPPED,
        ERROR
    }

    public enum Provider {
        GITHUB_ACTIONS,
        GITLAB_CI,
        JENKINS,
        TEAMCITY
    }
}
