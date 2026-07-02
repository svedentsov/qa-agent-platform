export interface SignalAnomalyDashboardQuery {
  projectId?: string;
  modelVersionId?: string;
  start?: string;
  end?: string;
  compareStart?: string;
  compareEnd?: string;
  anomalyStart?: string;
  anomalyEnd?: string;
  agentName?: string;
  agentLevel?: string;
  environment?: string;
  severity?: string;
  status?: string;
  signalCode?: string;
  limit?: number;
  relatedRunLimit?: number;
}

export interface SignalAnomalyDashboardResponse {
  headerMeta?: {
    generatedAt?: string | null;
    projectId?: string | null;
    modelVersionId?: string | null;
    periodStart?: string | null;
    periodEnd?: string | null;
    compareStart?: string | null;
    compareEnd?: string | null;
    selectedSignalCode?: string | null;
    dataFreshness?: string | null;
  } | null;
  summary?: {
    activeAnomalies?: number | null;
    criticalSpikes?: number | null;
    driftingSignals?: number | null;
    brokenSources?: number | null;
    confidenceLossPercent?: number | null;
    status?: string | null;
    statusReasons?: string[];
  } | null;
  kpis: SignalAnomalyKpiDto[];
  signals: SignalAnomalySignalCardDto[];
  anomalies: SignalAnomalyRowDto[];
  selectedSignal?: SignalAnomalySelectedSignalDto | null;
  filters?: {
    signalCodes?: string[];
    severities?: string[];
    statuses?: string[];
    agentNames?: string[];
    metricCodes?: string[];
    environments?: string[];
  } | null;
  dataQuality?: {
    status?: string | null;
    totalSamples?: number | null;
    currentSamples?: number | null;
    baselineSamples?: number | null;
    insufficientDataSignalCount?: number | null;
    notes?: string[];
  } | null;
  pageMeta?: {
    limit?: number | null;
    returnedAnomalies?: number | null;
    totalAnomalies?: number | null;
    relatedRunLimit?: number | null;
  } | null;
}

export interface SignalAnomalyKpiDto {
  code: string;
  title: string;
  value?: number | null;
  formattedValue?: string | null;
  delta?: number | null;
  formattedDelta?: string | null;
  trend?: string | null;
  status?: string | null;
  description?: string | null;
}

export interface SignalAnomalySignalCardDto {
  signalCode: string;
  displayName?: string | null;
  unit?: string | null;
  direction?: string | null;
  currentValue?: number | null;
  formattedCurrentValue?: string | null;
  baselineValue?: number | null;
  formattedBaselineValue?: string | null;
  expectedMin?: number | null;
  expectedMax?: number | null;
  formattedExpectedRange?: string | null;
  zScore?: number | null;
  driftScore?: number | null;
  severity?: string | null;
  status?: string | null;
  sampleCount?: number | null;
  affectedMetricCodes?: string[];
  series: Array<{
    timestamp?: string | null;
    observedValue?: number | null;
    formattedObservedValue?: string | null;
    expectedMin?: number | null;
    expectedMax?: number | null;
    anomalous?: boolean;
    severity?: string | null;
    runId?: string | null;
  }>;
  anomalyWindows: Array<{
    startedAt?: string | null;
    endedAt?: string | null;
    peakValue?: number | null;
    formattedPeakValue?: string | null;
    zScore?: number | null;
    severity?: string | null;
    status?: string | null;
    sampleCount?: number | null;
  }>;
}

export interface SignalAnomalyRowDto {
  anomalyId?: string | null;
  signalCode: string;
  signalName?: string | null;
  observedValue?: number | null;
  formattedObservedValue?: string | null;
  expectedRange?: string | null;
  expectedMin?: number | null;
  expectedMax?: number | null;
  zScore?: number | null;
  driftScore?: number | null;
  affectedMetrics: Array<{
    metricCode?: string | null;
    metricName?: string | null;
    groupCode?: string | null;
    direction?: string | null;
    impactLevel?: string | null;
  }>;
  affectedAgents: string[];
  severity?: string | null;
  status?: string | null;
  firstDetected?: string | null;
  lastDetected?: string | null;
  linkedRunCount?: number | null;
  drillDownParams?: Record<string, string> | null;
}

export interface SignalAnomalySelectedSignalDto {
  signalCode: string;
  displayName?: string | null;
  overview?: string | null;
  possibleCauses: Array<{
    code?: string | null;
    title?: string | null;
    description?: string | null;
    evidence?: string | null;
    confidence?: number | null;
  }>;
  relatedRuns: SignalAnomalyRelatedRunDto[];
  recommendedActions: Array<{
    code?: string | null;
    title?: string | null;
    description?: string | null;
    priority?: string | null;
    actionType?: string | null;
    rationale?: string | null;
    expectedImpact?: Record<string, unknown> | null;
    linkParams?: Record<string, string> | null;
  }>;
  confidenceRecommendation?: {
    currentConfidence?: number | null;
    recommendedConfidence?: number | null;
    confidenceDelta?: number | null;
    confidenceLevel?: string | null;
    reason?: string | null;
    appliedSignals?: string[];
  } | null;
  detectionMetadata?: {
    detectionModel?: string | null;
    minimumSampleCount?: number | null;
    zScoreWarningThreshold?: number | null;
    zScoreCriticalThreshold?: number | null;
    ewmaAlpha?: number | null;
    baselineStart?: string | null;
    baselineEnd?: string | null;
    baselineSampleCount?: number | null;
    dataStatus?: string | null;
  } | null;
}

export interface SignalAnomalyRelatedRunDto {
  runId?: string | null;
  scorecardId?: string | null;
  projectId?: string | null;
  modelVersionId?: string | null;
  startedAt?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  environment?: string | null;
  signalValue?: number | null;
  formattedSignalValue?: string | null;
  score?: number | null;
  verdict?: string | null;
  anomalyStatus?: string | null;
  inspectorPath?: string | null;
}
