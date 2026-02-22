package com.example.ragollama.agent.pipelines.core.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Сущность для хранения истории запусков пайплайнов.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("pipeline_execution_history")
public class PipelineExecution {

    @Id
    private UUID id;

    @Column("pipeline_name")
    private String pipelineName;

    @Column("status")
    private Status status;

    @Column("triggered_by")
    private String triggeredBy;

    @Column("input_arguments")
    private Map<String, Object> inputArguments;

    @Column("output_result")
    private Map<String, Object> outputResult;

    @Column("error_message")
    private String errorMessage;

    @Column("started_at")
    private Instant startedAt;

    @Column("completed_at")
    private Instant completedAt;

    @Column("duration_ms")
    private Long durationMs;

    @Column("stage_results")
    private List<StageResult> stageResults;

    /**
     * Статус выполнения пайплайна.
     */
    public enum Status {
        RUNNING,
        COMPLETED,
        FAILED,
        CANCELLED,
        PENDING_APPROVAL
    }

    /**
     * Результат выполнения этапа.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class StageResult {
        private int stageIndex;
        private String stageName;
        private List<AgentResult> agentResults;
        private Instant startedAt;
        private Instant completedAt;
        private Long durationMs;
        private Status status;
    }

    /**
     * Результат выполнения агента в рамках этапа.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AgentResult {
        private String agentName;
        private Status status;
        private String summary;
        private Map<String, Object> output;
    }
}
