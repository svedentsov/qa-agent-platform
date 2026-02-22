package com.example.ragollama.agent.git.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;

/**
 * Метрики отдельного Pull Request.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PullRequestMetrics {
    
    /**
     * ID пул-реквеста.
     */
    private String prId;
    
    /**
     * Номер PR.
     */
    private int prNumber;
    
    /**
     * Заголовок PR.
     */
    private String title;
    
    /**
     * Автор PR.
     */
    private String author;
    
    /**
     * Статус PR.
     */
    private PRStatus status;
    
    /**
     * Время создания.
     */
    private Instant createdAt;
    
    /**
     * Время последнего обновления.
     */
    private Instant updatedAt;
    
    /**
     * Время merge/closed.
     */
    private Instant closedAt;
    
    /**
     * Время до первого ревью.
     */
    private Long timeToFirstReviewMs;
    
    /**
     * Время до merge.
     */
    private Long timeToMergeMs;
    
    /**
     * Количество комментариев.
     */
    private int commentsCount;
    
    /**
     * Количество review комментариев.
     */
    private int reviewCommentsCount;
    
    /**
     * Количество approvals.
     */
    private int approvalsCount;
    
    /**
     * Reviewers.
     */
    private List<String> reviewers;
    
    /**
     * Изменённые строки (+).
     */
    private int additions;
    
    /**
     * Удалённые строки (-).
     */
    private int deletions;
    
    /**
     * Изменённые файлы.
     */
    private int changedFiles;
    
    /**
     * Есть конфликты.
     */
    private boolean hasConflicts;
    
    /**
     * Source branch.
     */
    private String sourceBranch;
    
    /**
     * Target branch.
     */
    private String targetBranch;
    
    /**
     * URL PR.
     */
    private String webUrl;

    /**
     * Статус Pull Request.
     */
    public enum PRStatus {
        OPEN,
        MERGED,
        CLOSED,
        DRAFT
    }
}