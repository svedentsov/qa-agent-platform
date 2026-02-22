package com.example.ragollama.agent.history;

import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * Сущность для хранения истории запусков AI-агентов.
 * Позволяет отслеживать метрики выполнения, результаты и ошибки.
 */
@Table("agent_execution_history")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentExecutionHistory {

    @Id
    private UUID id;

    @Column("agent_name")
    private String agentName;

    @Column("pipeline_name")
    private String pipelineName;

    @Column("execution_id")
    private UUID executionId;

    @Column("test_case_id")
    private UUID testCaseId;

    @Column("project_id")
    private UUID projectId;

    @Column("status")
    private Status status;

    @Column("input_payload")
    private Map<String, Object> inputPayload;

    @Column("output_result")
    private Map<String, Object> outputResult;

    @Column("summary")
    private String summary;

    @Column("error_message")
    private String errorMessage;

    @Column("duration_ms")
    private Long durationMs;

    @Column("started_at")
    private OffsetDateTime startedAt;

    @Column("completed_at")
    private OffsetDateTime completedAt;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    /**
     * Статус выполнения агента
     */
    public enum Status {
        RUNNING,
        SUCCESS,
        FAILURE
    }
}