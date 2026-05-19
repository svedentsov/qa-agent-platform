export interface AbExperimentListResponse {
  items: AbExperimentListItem[];
  total: number;
}

export interface AbExperimentListItem {
  id: string;
  projectId?: string | null;
  code: string;
  name: string;
  description?: string | null;
  experimentType: string;
  scenarioName?: string | null;
  status: string;
  environment?: string | null;
  packageCode?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  language?: string | null;
  modelName?: string | null;
  temperature?: number | null;
  periodStart?: string | null;
  periodEnd?: string | null;
  ownerName?: string | null;
  confidence?: number | null;
  currentRunId?: string | null;
  winningVariantId?: string | null;
  updatedAt?: string | null;
}

export interface AbExperimentDetailsResponse {
  header: AbExperimentHeader;
  variants: AbVariantPane[];
  metrics: AbMetricComparisonRow[];
  trend: AbTrendPanel;
  problemCases: AbProblemCase[];
  recommendations: AbRecommendationPanel;
  promptDiff: AbPromptDiff;
  runProgress: AbRunProgress;
  actions: AbActionState;
}

export interface AbExperimentHeader {
  id: string;
  projectId?: string | null;
  code: string;
  name: string;
  description?: string | null;
  experimentType: string;
  scenarioName?: string | null;
  status: string;
  environment?: string | null;
  packageCode?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  language?: string | null;
  modelName?: string | null;
  temperature?: number | null;
  periodStart?: string | null;
  periodEnd?: string | null;
  ownerName?: string | null;
  confidence?: number | null;
  currentRunId?: string | null;
  winningVariantId?: string | null;
  summary: Record<string, unknown>;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface AbVariantPane {
  id: string;
  role: 'BASELINE' | 'VARIANT' | string;
  label: string;
  versionLabel?: string | null;
  modelVersionId?: string | null;
  promptId?: string | null;
  promptVersion?: string | null;
  promptTitle?: string | null;
  promptContent: string;
  promptVariables: Record<string, unknown>;
  authorName?: string | null;
  tokenCount: number;
  tokenDeltaPercent?: number | null;
  primaryVariant: boolean;
}

export interface AbMetricComparisonRow {
  metricCode: string;
  metricName: string;
  unit?: string | null;
  direction: 'HIGHER_IS_BETTER' | 'LOWER_IS_BETTER' | string;
  baselineValue?: number | null;
  variantValue?: number | null;
  deltaValue?: number | null;
  deltaPercent?: number | null;
  status: 'positive' | 'negative' | 'neutral' | string;
  sparkline: number[];
}

export interface AbTrendPanel {
  title: string;
  metricCode: string;
  baselineLabel: string;
  variantLabel: string;
  points: Array<{
    label: string;
    baseline?: number | null;
    variant?: number | null;
  }>;
}

export interface AbProblemCase {
  question: string;
  baselineResult: string;
  variantResult: string;
  problemType: string;
  priority: 'HIGH' | 'MEDIUM' | 'LOW' | string;
  inspectorPath?: string | null;
}

export interface AbRecommendationPanel {
  verdict: string;
  confidence?: number | null;
  items: Array<{
    text: string;
    tone: 'positive' | 'warning' | 'negative' | 'info' | string;
  }>;
}

export interface AbPromptDiff {
  baselineVariantId?: string | null;
  variantVariantId?: string | null;
  lines: Array<{
    baselineLine: number;
    variantLine: number;
    type: 'UNCHANGED' | 'ADDED' | 'REMOVED' | string;
    content: string;
  }>;
}

export interface AbRunProgress {
  runId?: string | null;
  status: string;
  progressPercent: number;
  startedAt?: string | null;
  completedAt?: string | null;
  errorMessage?: string | null;
  steps: AbRunProgressStep[];
}

export interface AbRunProgressStep {
  stepKey: string;
  order: number;
  title: string;
  description?: string | null;
  status: string;
  progressPercent: number;
  startedAt?: string | null;
  finishedAt?: string | null;
}

export interface AbActionState {
  canLaunchRun: boolean;
  canPromoteVariant: boolean;
  canCancelRun: boolean;
  promoteDisabledReason?: string | null;
}

export interface AbExperimentRunRequest {
  requestedBy?: string;
  forceRecalculate?: boolean;
}

export interface AbExperimentPromoteRequest {
  variantId?: string;
  requestedBy?: string;
  comment?: string;
}

export interface AbExperimentCreateRequest {
  projectId?: string;
  code?: string;
  name: string;
  description?: string;
  experimentType?: string;
  scenarioName?: string;
  environment?: string;
  packageCode?: string;
  agentName?: string;
  agentLevel?: string;
  language?: string;
  modelName?: string;
  temperature?: number;
  ownerName?: string;
  baselineLabel?: string;
  baselineVersionLabel?: string;
  baselinePromptContent: string;
  variantLabel?: string;
  variantVersionLabel?: string;
  variantPromptContent: string;
  createdBy?: string;
}

export type AbRunProgressResponse = AbRunProgress & {
  experimentId: string;
};
