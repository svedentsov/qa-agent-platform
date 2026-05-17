package com.svedentsov.qa.agentops.application.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
@ConfigurationProperties(prefix = "agentops.alerting")
public class AgentOpsAlertingProperties {

    private int dashboardRefreshIntervalSeconds = 15;
    private int escalationBatchSize = 50;
    private int autoCloseBatchSize = 50;
    private Duration staleInactivityWindow = Duration.ofHours(24);
    private String autoCloseActor = "agentops-auto-close-worker";
    private boolean metricRecoveredAutoCloseEnabled = true;
    private boolean hardGateRecoveredAutoCloseEnabled = true;
    private boolean staleAutoCloseEnabled = true;
    private Duration deduplicationWindow = Duration.ofMinutes(5);
    private int deduplicationSimilarityThresholdPercent = 85;
    private String deduplicationKeyPattern = "project:model:agent:environment:scenario_package:source";
    private String deduplicationDisplayKeyPattern = "метрика + агент + среда + пакет сценариев";

    public int getDashboardRefreshIntervalSeconds() {
        return dashboardRefreshIntervalSeconds;
    }

    public void setDashboardRefreshIntervalSeconds(int dashboardRefreshIntervalSeconds) {
        this.dashboardRefreshIntervalSeconds = dashboardRefreshIntervalSeconds;
    }

    public int getEscalationBatchSize() {
        return escalationBatchSize;
    }

    public void setEscalationBatchSize(int escalationBatchSize) {
        this.escalationBatchSize = escalationBatchSize;
    }

    public int getAutoCloseBatchSize() {
        return autoCloseBatchSize;
    }

    public void setAutoCloseBatchSize(int autoCloseBatchSize) {
        this.autoCloseBatchSize = autoCloseBatchSize;
    }

    public Duration getStaleInactivityWindow() {
        return staleInactivityWindow;
    }

    public void setStaleInactivityWindow(Duration staleInactivityWindow) {
        this.staleInactivityWindow = staleInactivityWindow;
    }

    public String getAutoCloseActor() {
        return autoCloseActor;
    }

    public void setAutoCloseActor(String autoCloseActor) {
        this.autoCloseActor = autoCloseActor;
    }

    public boolean isMetricRecoveredAutoCloseEnabled() {
        return metricRecoveredAutoCloseEnabled;
    }

    public void setMetricRecoveredAutoCloseEnabled(boolean metricRecoveredAutoCloseEnabled) {
        this.metricRecoveredAutoCloseEnabled = metricRecoveredAutoCloseEnabled;
    }

    public boolean isHardGateRecoveredAutoCloseEnabled() {
        return hardGateRecoveredAutoCloseEnabled;
    }

    public void setHardGateRecoveredAutoCloseEnabled(boolean hardGateRecoveredAutoCloseEnabled) {
        this.hardGateRecoveredAutoCloseEnabled = hardGateRecoveredAutoCloseEnabled;
    }

    public boolean isStaleAutoCloseEnabled() {
        return staleAutoCloseEnabled;
    }

    public void setStaleAutoCloseEnabled(boolean staleAutoCloseEnabled) {
        this.staleAutoCloseEnabled = staleAutoCloseEnabled;
    }

    public Duration getDeduplicationWindow() {
        return deduplicationWindow;
    }

    public void setDeduplicationWindow(Duration deduplicationWindow) {
        this.deduplicationWindow = deduplicationWindow;
    }

    public int getDeduplicationSimilarityThresholdPercent() {
        return deduplicationSimilarityThresholdPercent;
    }

    public void setDeduplicationSimilarityThresholdPercent(int deduplicationSimilarityThresholdPercent) {
        this.deduplicationSimilarityThresholdPercent = deduplicationSimilarityThresholdPercent;
    }

    public String getDeduplicationKeyPattern() {
        return deduplicationKeyPattern;
    }

    public void setDeduplicationKeyPattern(String deduplicationKeyPattern) {
        this.deduplicationKeyPattern = deduplicationKeyPattern;
    }

    public String getDeduplicationDisplayKeyPattern() {
        return deduplicationDisplayKeyPattern;
    }

    public void setDeduplicationDisplayKeyPattern(String deduplicationDisplayKeyPattern) {
        this.deduplicationDisplayKeyPattern = deduplicationDisplayKeyPattern;
    }
}
