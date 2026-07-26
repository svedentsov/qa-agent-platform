import type { AgentOpsVerdict } from '../types';

export interface AgentEvaluationOverviewResponse {
  summary: {
    totalAgents: number;
    passCount: number;
    warnCount: number;
    failCount: number;
    blockedCount: number;
  };
  agents: Array<{
    scorecardId: string;
    runId?: string | null;
    projectId?: string | null;
    agentName: string;
    agentLevel?: string | null;
    score: number;
    verdict: AgentOpsVerdict;
    lastCalculatedAt: string;
  }>;
  pageMeta?: {
    offset: number;
    limit: number;
    returned: number;
    hasMore: boolean;
  } | null;
}

export interface AgentMetricsDashboardQuery {
  projectId?: string;
  modelVersionId?: string;
  start?: string;
  end?: string;
  compareStart?: string;
  compareEnd?: string;
  agentLevel?: string;
  verdict?: string;
  agentName?: string;
  sortBy?: string;
  sortDirection?: 'asc' | 'desc' | string;
  offset?: number;
  limit?: number;
}

export interface AgentMetricsEvaluationRunRequest {
  projectId?: string | null;
  modelVersionId?: string | null;
  packageCode: string;
  environment?: string;
  agentLevel?: string;
  verdict?: string;
  agentName?: string;
  start?: string;
  end?: string;
  sortBy?: string;
  sortDirection?: 'asc' | 'desc' | string;
  limit?: number;
  language?: string;
  modelName?: string;
  temperature?: number;
  createdBy?: string;
}

export interface AgentMetricsEvaluationRunResponse {
  requestedAgents: number;
  createdRuns: number;
  skippedAgents: number;
  failedAgents: number;
  items: Array<{
    agentName?: string | null;
    agentLevel?: string | null;
    status: string;
    reason?: string | null;
    runId?: string | null;
    scorecardId?: string | null;
  }>;
}

export interface AgentMetricsDashboardResponse {
  headerMeta: {
    generatedAt: string;
    projectId?: string | null;
    modelVersionId?: string | null;
    periodStart?: string | null;
    periodEnd?: string | null;
    compareStart?: string | null;
    compareEnd?: string | null;
    baselineFound: boolean;
    dataFreshness?: string | null;
    dataQualityStatus?: 'full_data' | 'partial_data' | 'stale_data' | 'no_data' | string | null;
    dataQualityWarnings?: string[];
    runtimeRunCount?: number;
    scorecardCount?: number;
    tokenMeasuredRunCount?: number;
    costMeasuredRunCount?: number;
    latestDataAt?: string | null;
    actionPlanUrl?: string | null;
  };
  kpis: Array<{
    key: string;
    title: string;
    value?: number | null;
    formattedValue?: string | null;
    unit?: string | null;
    delta?: number | null;
    deltaUnit?: string | null;
    deltaDirection?: 'improved' | 'degraded' | 'flat' | string | null;
    severity?: 'good' | 'warning' | 'critical' | string | null;
    sourceMetricCode?: string | null;
  }>;
  levelSummaries: Array<{
    agentLevel: string;
    score?: number | null;
    status?: 'good' | 'warning' | 'attention' | 'no_data' | string | null;
    scoreDelta?: number | null;
    successRate?: number | null;
    reliability?: number | null;
    safety?: number | null;
    p95LatencySec?: number | null;
    failures: number;
    hardGateViolations: number;
    agentCount: number;
    runCount?: number;
    knownOutcomeRunCount?: number;
    scoredAgentCount?: number;
  }>;
  agents: Array<{
    scorecardId?: string | null;
    projectId?: string | null;
    agentName: string;
    agentLevel?: string | null;
    modelName?: string | null;
    score?: number | null;
    verdict?: AgentOpsVerdict | null;
    scoreSource?: 'scorecard' | 'not_evaluated' | string | null;
    scoreTrend?: Array<{
      timestamp?: string | null;
      value?: number | null;
    }>;
    executionStatus?: string | null;
    runCount?: number;
    knownOutcomeRunCount?: number;
    successfulRunCount?: number;
    technicalSuccessRate?: number | null;
    costUsd?: number | null;
    totalTokens?: number | null;
    tokenMeasuredRunCount?: number;
    costMeasuredRunCount?: number;
    p95LatencySec?: number | null;
    failures: number;
    hardGateViolation: boolean;
    lastRunId?: string | null;
    lastRunAt?: string | null;
    lastCalculatedAt?: string | null;
  }>;
  topRisks: Array<{
    title: string;
    description?: string | null;
    severity?: string | null;
    entityType?: string | null;
    entityId?: string | null;
    agentLevel?: string | null;
    metricCode?: string | null;
    currentValue?: number | null;
    baselineValue?: number | null;
    delta?: number | null;
  }>;
  degradingMetrics: Array<{
    metricCode: string;
    metricName?: string | null;
    scope?: string | null;
    agentLevel?: string | null;
    currentValue?: number | null;
    baselineValue?: number | null;
    delta?: number | null;
    deltaDirection?: string | null;
    severity?: string | null;
    unit?: string | null;
  }>;
  recommendedActions: Array<{
    code: string;
    title: string;
    description?: string | null;
    priority?: string | null;
    status?: string | null;
    agentLevel?: string | null;
    agentName?: string | null;
    metricCode?: string | null;
    sourceRiskTitle?: string | null;
  }>;
  actionPlan?: {
    totalActions: number;
    openActions: number;
    inProgressActions: number;
    completedActions: number;
    dismissedActions: number;
    completionPercent?: number | null;
    status?: string | null;
    url?: string | null;
  } | null;
  hardGateSummary: {
    totalViolations: number;
    delta?: number | null;
    violatingAgents: string[];
    violatingMetrics: string[];
    highestSeverity?: string | null;
    evaluatedScorecardCount?: number;
    evaluationStatus?: 'evaluated' | 'not_evaluated' | string | null;
    items: Array<{
      scorecardId?: string | null;
      agentName?: string | null;
      agentLevel?: string | null;
      metricCode?: string | null;
      metricName?: string | null;
      groupCode?: string | null;
      rawValue?: number | null;
      failThreshold?: number | null;
      reason?: string | null;
      severity?: string | null;
    }>;
  };
  pageMeta?: {
    offset: number;
    limit: number;
    returned: number;
    total: number;
    hasMore: boolean;
  } | null;
}

export interface TrendsDriftDashboardQuery {
  projectId?: string;
  modelVersionId?: string;
  start?: string;
  end?: string;
  compareStart?: string;
  compareEnd?: string;
  agentName?: string;
  agentLevel?: string;
  metricCodes?: string[];
  severity?: string;
  status?: string;
  groupBy?: string;
  interval?: 'hour' | 'day' | string;
  selectedMetricCode?: string;
  selectedAgentName?: string;
  sortBy?: string;
  sortDirection?: 'asc' | 'desc' | string;
  offset?: number;
  limit?: number;
}

export interface TrendsDriftDashboardResponse {
  headerMeta: {
    generatedAt?: string | null;
    projectId?: string | null;
    modelVersionId?: string | null;
    periodStart?: string | null;
    periodEnd?: string | null;
    compareStart?: string | null;
    compareEnd?: string | null;
    currentBucketStart?: string | null;
    currentBucketEnd?: string | null;
    baselineWindowStart?: string | null;
    baselineWindowEnd?: string | null;
    baselineFound?: boolean;
    dataFreshness?: string | null;
    dataQualityStatus?: string | null;
    dataQualityWarnings?: string[];
    selectedMetricCode?: string | null;
    selectedAgentName?: string | null;
  };
  filters?: {
    projectId?: string | null;
    modelVersionId?: string | null;
    start?: string | null;
    end?: string | null;
    compareStart?: string | null;
    compareEnd?: string | null;
    agentName?: string | null;
    agentLevel?: string | null;
    metricCodes?: string[];
    severity?: string | null;
    status?: string | null;
    groupBy?: string | null;
    interval?: string | null;
    selectedMetricCode?: string | null;
    selectedAgentName?: string | null;
    availableMetricCodes?: string[];
    availableAgentNames?: string[];
    availableAgentLevels?: string[];
    availableSeverities?: string[];
    availableStatuses?: string[];
  } | null;
  kpis: Array<{
    key: string;
    title: string;
    value?: number | null;
    formattedValue?: string | null;
    unit?: string | null;
    delta?: number | null;
    formattedDelta?: string | null;
    deltaUnit?: string | null;
    deltaDirection?: string | null;
    severity?: string | null;
    sourceMetricCode?: string | null;
    sourceType?: string | null;
    currentSampleCount?: number | null;
    baselineSampleCount?: number | null;
    currentStdDev?: number | null;
    baselineStdDev?: number | null;
    severityReason?: string | null;
    periodLabel?: string | null;
    comparePeriodLabel?: string | null;
  }>;
  metricTrends: Array<{
    metricCode: string;
    metricName?: string | null;
    unit?: string | null;
    direction?: string | null;
    points: Array<{
      timestamp?: string | null;
      value?: number | null;
      formattedValue?: string | null;
      baselineValue?: number | null;
      formattedBaselineValue?: string | null;
      severity?: string | null;
      sampleCount?: number | null;
      delta?: number | null;
      formattedDelta?: string | null;
      deltaDirection?: string | null;
    }>;
  }>;
  driftHeatmap: {
    metricCodes: string[];
    metricNames: string[];
    metricGroups?: Array<{
      groupCode?: string | null;
      groupName?: string | null;
      startIndex?: number | null;
      span?: number | null;
      metricCodes?: string[];
    }>;
    rows: Array<{
      agentName: string;
      agentLevel?: string | null;
      maxSeverity?: string | null;
      cells: Array<{
        agentName: string;
        agentLevel?: string | null;
        metricCode: string;
        metricName?: string | null;
        currentValue?: number | null;
        formattedCurrentValue?: string | null;
        baselineValue?: number | null;
        formattedBaselineValue?: string | null;
        delta?: number | null;
        formattedDelta?: string | null;
        relativeDeltaPercent?: number | null;
        zScore?: number | null;
        driftScore?: number | null;
        severity?: string | null;
        status?: string | null;
        direction?: string | null;
        unit?: string | null;
        groupCode?: string | null;
        groupName?: string | null;
        sourceType?: string | null;
        lastSeenAt?: string | null;
        currentSampleCount?: number | null;
        baselineSampleCount?: number | null;
        currentStdDev?: number | null;
        baselineStdDev?: number | null;
        severityReason?: string | null;
        thresholdContext?: string | null;
        tooltip?: string | null;
      }>;
    }>;
    minZScore?: number | null;
    maxZScore?: number | null;
  };
  regressions: Array<{
    anomalyId: string;
    detectedAt?: string | null;
    agentName?: string | null;
    agentLevel?: string | null;
    metricCode: string;
    metricName?: string | null;
    severity?: string | null;
    delta?: number | null;
    formattedDelta?: string | null;
    zScore?: number | null;
    duration?: string | null;
    status?: string | null;
    currentValue?: number | null;
    formattedCurrentValue?: string | null;
    baselineValue?: number | null;
    formattedBaselineValue?: string | null;
    unit?: string | null;
    direction?: string | null;
    linkedRunCount?: number | null;
    anomalyType?: string | null;
    relatedRunIds?: string[];
    drillDownParams?: Record<string, string> | null;
    detectionModel?: string | null;
    confidenceDeltaPct?: number | null;
    confidenceLabel?: string | null;
    baselineWindowLabel?: string | null;
    currentWindowLabel?: string | null;
    severityReason?: string | null;
  }>;
  selectedDrift?: {
    title?: string | null;
    metricCode?: string | null;
    metricName?: string | null;
    agentName?: string | null;
    severity?: string | null;
    status?: string | null;
    explanation?: string | null;
    currentValue?: number | null;
    formattedCurrentValue?: string | null;
    baselineValue?: number | null;
    formattedBaselineValue?: string | null;
    delta?: number | null;
    formattedDelta?: string | null;
    relativeDeltaPercent?: number | null;
    zScore?: number | null;
    periodStart?: string | null;
    periodEnd?: string | null;
    compareStart?: string | null;
    compareEnd?: string | null;
    affectedAgents?: Array<{
      agentName?: string | null;
      agentLevel?: string | null;
      currentValue?: number | null;
      formattedCurrentValue?: string | null;
      baselineValue?: number | null;
      formattedBaselineValue?: string | null;
      delta?: number | null;
      formattedDelta?: string | null;
      severity?: string | null;
    }>;
    verdictChanges?: Array<{
      agentName?: string | null;
      agentLevel?: string | null;
      fromVerdict?: string | null;
      toVerdict?: string | null;
      currentScore?: number | null;
      baselineScore?: number | null;
    }>;
    verdictDistribution?: Array<{
      category?: string | null;
      label?: string | null;
      currentCount?: number | null;
      baselineCount?: number | null;
      currentPercent?: number | null;
      baselinePercent?: number | null;
      deltaPercent?: number | null;
      formattedCurrentPercent?: string | null;
      formattedBaselinePercent?: string | null;
      formattedDeltaPercent?: string | null;
    }>;
    alertStatus?: {
      sourceAlertId?: string | null;
      level?: string | null;
      createdAt?: string | null;
      openedAt?: string | null;
      lastTriggeredAt?: string | null;
      frequency?: string | null;
      channel?: string | null;
      channels?: string[];
      status?: string | null;
    } | null;
    recommendedActions?: Array<{
      code?: string | null;
      title?: string | null;
      description?: string | null;
      priority?: string | null;
      status?: string | null;
      actionType?: string | null;
      sourceAnomalyId?: string | null;
      metricCode?: string | null;
      agentName?: string | null;
      expectedImpact?: Record<string, unknown> | null;
      linkParams?: Record<string, string> | null;
    }>;
    drillDownParams?: Record<string, string> | null;
    currentWindowLabel?: string | null;
    baselineWindowLabel?: string | null;
    comparePeriodLabel?: string | null;
    severityReason?: string | null;
    detectionModel?: string | null;
    confidenceDeltaPct?: number | null;
    relatedLinks?: Array<{
      code?: string | null;
      title?: string | null;
      type?: string | null;
      path?: string | null;
    }>;
    recentChanges?: Array<{
      entityType?: string | null;
      entityName?: string | null;
      action?: string | null;
      actor?: string | null;
      changedAt?: string | null;
      details?: Record<string, unknown> | null;
    }>;
  } | null;
  dataQuality?: {
    status?: string | null;
    currentSampleCount?: number | null;
    baselineSampleCount?: number | null;
    baselineFound?: boolean;
    warnings?: string[];
    notes?: string[];
  } | null;
  pageMeta?: {
    offset: number;
    limit: number;
    returned: number;
    total: number;
    hasMore: boolean;
  } | null;
}

export interface MetricsHubQuery {
  modelVersionId?: string;
  projectId?: string;
  agentName?: string;
  start?: string;
  end?: string;
  compareStart?: string;
  compareEnd?: string;
  compareModelVersionId?: string;
  useCache?: boolean;
}

export interface AgentEvaluationQuery {
  projectId?: string;
  modelVersionId?: string;
  start?: string;
  end?: string;
  verdict?: string;
  agentLevel?: string;
  offset?: number;
  limit?: number;
}
