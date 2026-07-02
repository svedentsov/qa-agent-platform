import type {
  RunInspectorExtractedSignal,
  RunInspectorMetricImpact,
  RunInspectorQuery,
  RunInspectorSelectedContext,
  RunInspectorSignalValue,
  RunLineageArtifact,
} from '../types';

export interface AgentEvaluationPanelQuery extends RunInspectorQuery {
  start?: string;
  end?: string;
  compareStart?: string;
  compareEnd?: string;
}

export interface AgentEvaluationPanelResponse {
  header: {
    runId: string;
    scorecardId?: string | null;
    modelVersionId?: string | null;
    projectId?: string | null;
    agentName?: string | null;
    agentLevel?: string | null;
    scenario?: string | null;
    modelName?: string | null;
    environment?: string | null;
    status?: string | null;
    verdict?: string | null;
    startedAt?: string | null;
    calculatedAt?: string | null;
    durationMs?: number | null;
    totalScore?: number | null;
    adjustedScore?: number | null;
    confidence?: number | null;
  };
  context: {
    periodStart?: string | null;
    periodEnd?: string | null;
    compareStart?: string | null;
    compareEnd?: string | null;
    selectedSignalCode?: string | null;
    selectedMetricCode?: string | null;
    includeTracePayload: boolean;
    baselineFound: boolean;
    dataQualityStatus?: string | null;
    dataQualityWarnings: string[];
  };
  agentCatalog: Array<{
    level: string;
    title: string;
    total: number;
    agents: Array<{
      name: string;
      description?: string | null;
      implementationClass?: string | null;
      level?: string | null;
      categoryCode?: string | null;
      categoryLabel?: string | null;
      tags: string[];
      promptTemplateName?: string | null;
      lastRunId?: string | null;
      lastRunAt?: string | null;
      selected: boolean;
    }>;
  }>;
  kpis: Array<{
    key: string;
    title: string;
    value?: number | null;
    formattedValue?: string | null;
    unit?: string | null;
    delta?: number | null;
    deltaUnit?: string | null;
    deltaDirection?: string | null;
    severity?: string | null;
    statusLabel?: string | null;
    source?: string | null;
  }>;
  secondaryMetrics: Array<{
    key: string;
    label: string;
    value?: string | null;
    unit?: string | null;
    severity?: string | null;
    source?: string | null;
  }>;
  baselineComparison: Array<{
    metricKey: string;
    label: string;
    baselineValue?: number | null;
    currentValue?: number | null;
    absoluteDelta?: number | null;
    percentDelta?: number | null;
    deltaDirection?: string | null;
    severity?: string | null;
    source?: string | null;
  }>;
  metricProfile: {
    axes: Array<{
      key: string;
      label: string;
      value?: number | null;
      baselineValue?: number | null;
      severity?: string | null;
    }>;
    baselineAxes: Array<{
      key: string;
      label: string;
      value?: number | null;
      baselineValue?: number | null;
      severity?: string | null;
    }>;
  };
  trends: {
    series: Array<{
      key: string;
      label: string;
      unit?: string | null;
      severity?: string | null;
      points: Array<{
        timestamp?: string | null;
        value?: number | null;
      }>;
    }>;
  };
  qualityChecks: Array<{
    code: string;
    name?: string | null;
    source?: string | null;
    severity?: string | null;
    status?: string | null;
    badgeLabel?: string | null;
    description?: string | null;
    signalCode?: string | null;
    metricCode?: string | null;
    actualValue?: unknown;
    expectedValue?: unknown;
    scoreImpact?: number | null;
    blocking: boolean;
  }>;
  trace: {
    summary: {
      eventCount: number;
      toolCallCount: number;
      durationMs?: number | null;
      status?: string | null;
    };
    timeline: Array<{
      id?: string | null;
      parentId?: string | null;
      type?: string | null;
      name?: string | null;
      status?: string | null;
      startedAt?: string | null;
      completedAt?: string | null;
      offsetMs?: number | null;
      durationMs?: number | null;
      payload?: Record<string, unknown> | null;
    }>;
    toolCalls: Array<{
      id?: string | null;
      name?: string | null;
      status?: string | null;
      startedAt?: string | null;
      offsetMs?: number | null;
      durationMs?: number | null;
      inputSummary?: string | null;
      outputSummary?: string | null;
      errorMessage?: string | null;
      payload?: Record<string, unknown> | null;
    }>;
  };
  dataTabs: {
    input: Record<string, unknown>;
    output: Record<string, unknown>;
    rawSignals: RunInspectorSignalValue[];
    derivedSignals: RunInspectorSignalValue[];
    metricsImpact: RunInspectorMetricImpact[];
    extractedSignals: RunInspectorExtractedSignal[];
    selectedContext?: RunInspectorSelectedContext | null;
  };
  artifacts: RunLineageArtifact[];
  runHistory: Array<{
    runId: string;
    status?: string | null;
    verdict?: string | null;
    startedAt?: string | null;
    durationMs?: number | null;
    costUsd?: number | null;
    totalTokens?: number | null;
    totalScore?: number | null;
    scoreDelta?: number | null;
    modelName?: string | null;
  }>;
  failedAssertions: Array<{
    code: string;
    title: string;
    source?: string | null;
    severity?: string | null;
    status?: string | null;
    expectedValue?: unknown;
    actualValue?: unknown;
    scenarioCode?: string | null;
    metricCode?: string | null;
    signalCode?: string | null;
  }>;
  scenarioCoverage: {
    total: number;
    passed: number;
    warning: number;
    failed: number;
    metricColumns: string[];
    rows: Array<{
      scenarioId?: string | null;
      scenarioCode?: string | null;
      title?: string | null;
      status?: string | null;
      score?: number | null;
      verdict?: string | null;
      riskLevel?: string | null;
      escalationRequired: boolean;
      cells: Array<{
        metricKey: string;
        status?: string | null;
        value?: number | null;
        label?: string | null;
      }>;
    }>;
  };
  recommendations: Array<{
    code?: string | null;
    title: string;
    description?: string | null;
    priority?: string | null;
    status?: string | null;
    metricCode?: string | null;
    signalCode?: string | null;
    expectedImpact?: number | null;
    sourceId?: string | null;
  }>;
  relatedEntities: {
    requirements: Array<{ id: string; label: string; type?: string | null; status?: string | null; relation?: string | null; uri?: string | null }>;
    testCases: Array<{ id: string; label: string; type?: string | null; status?: string | null; relation?: string | null; uri?: string | null }>;
    documents: Array<{ id: string; label: string; type?: string | null; status?: string | null; relation?: string | null; uri?: string | null }>;
    tools: Array<{ id: string; label: string; type?: string | null; status?: string | null; relation?: string | null; uri?: string | null }>;
    childAgents: Array<{ id: string; label: string; type?: string | null; status?: string | null; relation?: string | null; uri?: string | null }>;
  };
  verdictRail: {
    verdict?: string | null;
    status?: string | null;
    score?: number | null;
    maxScore?: number | null;
    title: string;
    message?: string | null;
    canApproveBaseline: boolean;
    regressionRisk: {
      value?: number | null;
      status?: string | null;
      label?: string | null;
      formula?: string | null;
      blockers: string[];
    };
    blockers: string[];
    weightedScores: Array<{
      key: string;
      label: string;
      value?: number | null;
      weightPercent?: number | null;
      severity?: string | null;
    }>;
  };
  pageMeta: {
    generatedAt?: string | null;
    kpiCount: number;
    checkCount: number;
    failedAssertionCount: number;
    artifactCount: number;
    runHistoryCount: number;
  };
}
