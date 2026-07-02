import type { RecommendationResponse } from '../types';

export interface SupportQualityQuery {
  projectId?: string;
  packageCode?: string;
  modelVersionId?: string;
  environment?: string;
  start?: string;
  end?: string;
  compareStart?: string;
  compareEnd?: string;
  compareModelVersionId?: string;
}

export interface SupportQualityRunRequest {
  projectId?: string | null;
  packageCode?: string;
  modelVersionId?: string | null;
  environment?: string;
  agentName?: string;
  agentLevel?: string;
  language?: string;
  modelName?: string;
  temperature?: number;
  periodStart?: string;
  periodEnd?: string;
  metricValues?: Record<string, number>;
  createdBy?: string;
}

export interface SupportQualityRunStartResponse {
  runId: string;
  status: string;
  scorecardId?: string | null;
}

export interface SupportQualityPageResponse {
  headerMeta: {
    modelVersionId?: string | null;
    projectId?: string | null;
    environment?: string | null;
    generatedAt: string;
    dataFreshness?: string | null;
  };
  scenarioPackages: Array<{
    id: string;
    code: string;
    name: string;
    description?: string | null;
    icon?: string | null;
    color?: string | null;
    scenarioCount: number;
    active: boolean;
  }>;
  activePackageCode?: string | null;
  metrics: Array<{
    index: number;
    metricId?: string | null;
    metricCode: string;
    metricName: string;
    description?: string | null;
    formula?: string | null;
    signalSource?: string | null;
    groupCode?: string | null;
    groupName?: string | null;
    weightPercent?: number | null;
    rawValue?: number | null;
    normalizedScore?: number | null;
    contribution?: number | null;
    status?: string | null;
    hardGate: boolean;
  }>;
  runPreview?: {
    runId: string;
    scorecardId?: string | null;
    status: string;
    scenarioPackage?: string | null;
    scenarioName?: string | null;
    language?: string | null;
    modelName?: string | null;
    agentName?: string | null;
    agentLevel?: string | null;
    temperature?: number | null;
    date?: string | null;
    score?: number | null;
    verdict?: string | null;
    recommendation?: string | null;
    escalation?: {
      escalationRequired: boolean;
      escalated: boolean;
      resolvedByAgent: boolean;
      escalationRule?: string | null;
      riskLevel?: string | null;
    } | null;
    dialogUrl?: string | null;
    logUrl?: string | null;
  } | null;
  contributionBreakdown?: {
    total?: number | null;
    positive: Array<{
      metricCode: string;
      metricName: string;
      contribution?: number | null;
      delta?: number | null;
      groupCode?: string | null;
      status?: string | null;
    }>;
    negative: Array<{
      metricCode: string;
      metricName: string;
      contribution?: number | null;
      delta?: number | null;
      groupCode?: string | null;
      status?: string | null;
    }>;
    all: Array<{
      metricCode: string;
      metricName: string;
      contribution?: number | null;
      delta?: number | null;
      groupCode?: string | null;
      status?: string | null;
    }>;
  } | null;
  recommendations: RecommendationResponse[];
}

export interface RagEvaluationDashboardQuery {
  projectId?: string;
  agentName?: string;
  modelVersionId?: string;
  environment?: string;
  scenarioPackageCode?: string;
  segment?: string;
  start?: string;
  end?: string;
  compareStart?: string;
  compareEnd?: string;
  selectedRunId?: string;
  selectedMetricCode?: string;
  selectedScenarioCode?: string;
}

export interface RagEvaluationFilterOption {
  value: string;
  label: string;
}

export interface RagEvaluationDashboardResponse {
  header: {
    title: string;
    subtitle?: string | null;
    periodLabel?: string | null;
    comparePeriodLabel?: string | null;
    updatedAt?: string | null;
    dataFreshnessStatus?: string | null;
  };
  filters: {
    agents: RagEvaluationFilterOption[];
    versions: RagEvaluationFilterOption[];
    scenarioPackages: RagEvaluationFilterOption[];
    segments: RagEvaluationFilterOption[];
    environments: RagEvaluationFilterOption[];
    selected: {
      projectId?: string | null;
      agentName?: string | null;
      modelVersionId?: string | null;
      environment?: string | null;
      scenarioPackageCode?: string | null;
      segment?: string | null;
      start?: string | null;
      end?: string | null;
      compareStart?: string | null;
      compareEnd?: string | null;
      selectedRunId?: string | null;
      selectedMetricCode?: string | null;
      selectedScenarioCode?: string | null;
    };
  };
  scenarioPackages: Array<{
    code: string;
    title: string;
    questionCount: number;
    score?: number | null;
    delta?: number | null;
    trend?: string | null;
    status?: string | null;
    iconKey?: string | null;
  }>;
  metrics: {
    groups: Array<{
      code: string;
      title: string;
      weight?: number | null;
      colorToken?: string | null;
      iconKey?: string | null;
    }>;
    rows: Array<{
      groupCode: string;
      metricCode: string;
      metricName: string;
      formulaLabel?: string | null;
      sourceLabel?: string | null;
      sourceSignalCode?: string | null;
      type?: string | null;
      targetLabel?: string | null;
      value?: number | null;
      delta?: number | null;
      direction?: string | null;
      quality?: string | null;
      status?: string | null;
      selected: boolean;
    }>;
    legend: Array<{
      code: string;
      label: string;
      colorToken?: string | null;
    }>;
  };
  answerPanel: {
    tabs: Array<{
      code: string;
      label: string;
      count: number;
      status?: string | null;
    }>;
    activeTab?: string | null;
    request?: string | null;
    scenario?: string | null;
    runId?: string | null;
    answer?: string | null;
    citations: Array<{
      rank: number;
      title?: string | null;
      sourceType?: string | null;
      version?: string | null;
      date?: string | null;
      page?: string | null;
      supportStatus?: string | null;
      snippet?: string | null;
    }>;
    trace: Array<{
      id?: string | null;
      eventType?: string | null;
      name?: string | null;
      status?: string | null;
      startedAt?: string | null;
      offsetMs?: number | null;
      durationMs?: number | null;
      toolName?: string | null;
      summary?: string | null;
    }>;
    signals: Array<{
      id?: string | null;
      code: string;
      signalType?: string | null;
      value?: unknown;
      numericValue?: number | null;
      unit?: string | null;
      source?: string | null;
      observedAt?: string | null;
      qualityStatus?: string | null;
    }>;
    evidenceSummary?: {
      citationCount?: number | null;
      artifactCount?: number | null;
      evidenceLinkCount?: number | null;
      traceEventCount?: number | null;
      signalCount?: number | null;
      inspectorPath?: string | null;
      evidenceTracePath?: string | null;
    } | null;
    jsonPreview?: Record<string, unknown> | null;
  };
  scoreSummary: {
    weightedScore?: number | null;
    grade?: string | null;
    gradeLabel?: string | null;
    scoreDelta?: number | null;
    mainReasons: string[];
  };
  metricContributions: Array<{
    groupCode: string;
    groupName: string;
    weight?: number | null;
    score?: number | null;
    contribution?: number | null;
    delta?: number | null;
  }>;
  checks: Array<{
    checkCode: string;
    title: string;
    status?: string | null;
    value?: number | null;
    details?: string | null;
    severity?: string | null;
  }>;
  metricDrilldown?: {
    metricCode?: string | null;
    metricName?: string | null;
    worstRuns: Array<{
      runId?: string | null;
      agentName?: string | null;
      scenarioCode?: string | null;
      scenarioName?: string | null;
      environment?: string | null;
      startedAt?: string | null;
      value?: number | null;
      status?: string | null;
      details?: string | null;
      inspectorPath?: string | null;
      evidenceTracePath?: string | null;
    }>;
    insights: string[];
  } | null;
  versionComparison: Array<{
    modelVersionId?: string | null;
    versionLabel?: string | null;
    score?: number | null;
    delta?: number | null;
    runCount: number;
    status?: string | null;
  }>;
  pageMeta: {
    hasBaseline: boolean;
    hasSampleRun: boolean;
    partialData: boolean;
    warnings: string[];
    emptyReasons: string[];
  };
}
