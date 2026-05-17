export interface AIAgentTestingOverview {
  agents: AIAgentTestingAgent[];
  recentRuns: AIAgentTestingRun[];
  analytics: AIAgentTestingAnalytics;
  successTrend: AIAgentTestingTrendPoint[];
  generatedAt: string;
}

export interface AIAgentTestingAgent {
  name: string;
  title: string;
  description: string;
  level: string;
  category?: string | null;
  categoryLabel?: string | null;
  status: string;
  latestRunAt?: string | null;
  runCount: number;
  successRate?: number | null;
}

export interface AIAgentTestingRun {
  id: string;
  agentName: string;
  title: string;
  status: string;
  verdict: string;
  durationMs?: number | null;
  startedAt?: string | null;
  completedAt?: string | null;
  source: 'history' | 'testbench' | string;
}

export interface AIAgentTestingAnalytics {
  agentsCount: number;
  totalRuns: number;
  passedRuns: number;
  failedRuns: number;
  runningRuns: number;
  testbenchRuns: number;
  successRate: number;
  successRateDelta: number;
  avgResponseTimeSeconds: number;
  avgResponseTimeDeltaSeconds: number;
}

export interface AIAgentTestingTrendPoint {
  label: string;
  value: number;
}

export interface AIAgentTestingRunDetail {
  run: RunIdentityDto;
  scenario?: ScenarioIdentityDto | null;
  agent: AgentIdentityDto;
  input: RunInputDto;
  prompt?: PromptSnapshotDto | null;
  output: RunOutputDto;
  metrics: RunMetricsDto;
  scorecard: RunScorecardDto;
  risk: RunRiskDto;
  qualityChecks: QualityCheckDetailDto[];
  trace: TraceEventDetailDto[];
  artifacts: ArtifactSummaryDto[];
  baseline?: BaselineSummaryDto | null;
  recommendation: RecommendationDto;
  generatedAt: string;
}

export interface RunIdentityDto {
  id: string;
  runSetId?: string | null;
  status: string;
  verdict?: string | null;
  progress?: number | null;
  currentStage?: string | null;
  startedAt?: string | null;
  completedAt?: string | null;
  durationMs?: number | null;
  errorMessage?: string | null;
}

export interface ScenarioIdentityDto {
  id?: string | null;
  versionId?: string | null;
  version?: string | null;
  code?: string | null;
  title?: string | null;
  packageTitle?: string | null;
}

export interface AgentIdentityDto {
  name: string;
  title: string;
  description?: string | null;
  level?: string | null;
  category?: string | null;
  categoryLabel?: string | null;
}

export interface RunInputDto {
  payload: Record<string, unknown>;
  expectedBehavior: Record<string, unknown>;
  policyConstraints: Record<string, unknown>;
  modelConfig: Record<string, unknown>;
}

export interface PromptSnapshotDto {
  renderedPrompt?: string | null;
  available: boolean;
}

export interface RunOutputDto {
  rawModelOutput?: string | null;
  parsedOutput: Record<string, unknown>;
  parsedItemCount: number;
  empty: boolean;
}

export interface RunMetricsDto {
  durationMs?: number | null;
  durationSeconds?: number | null;
  promptTokens?: number | null;
  completionTokens?: number | null;
  totalTokens?: number | null;
  estimatedCostUsd?: number | null;
  checksPassed: number;
  checksFailed: number;
  checksWarning: number;
  blockingFailures: number;
  traceEvents: number;
}

export interface RunScorecardDto {
  totalScore: number;
  verdict: string;
  verdictLabel: string;
  source: string;
  weightsVisibleByDefault: boolean;
  criteria: ScoreCriterionDto[];
}

export interface ScoreCriterionDto {
  code: string;
  label: string;
  score: number;
  weight?: number | null;
  contribution?: number | null;
  status: string;
  explanation?: string | null;
}

export interface RunRiskDto {
  level: 'LOW' | 'MEDIUM' | 'HIGH' | string;
  score: number;
  distribution: RiskDistributionDto[];
  factors: RiskFactorDto[];
  majorIssues: number;
  minorIssues: number;
}

export interface RiskDistributionDto {
  level: string;
  label: string;
  count: number;
  percent: number;
}

export interface RiskFactorDto {
  code: string;
  title: string;
  severity: string;
  explanation: string;
}

export interface QualityCheckDetailDto {
  code: string;
  title: string;
  status: string;
  blocking: boolean;
  summary?: string | null;
  details: Record<string, unknown>;
  sortOrder: number;
}

export interface TraceEventDetailDto {
  stage: string;
  status: string;
  progress?: number | null;
  message?: string | null;
  timestamp?: string | null;
}

export interface ArtifactSummaryDto {
  id: string;
  artifactType: string;
  title: string;
  internalUri: string;
  metadata: Record<string, unknown>;
  createdAt?: string | null;
}

export interface BaselineSummaryDto {
  id: string;
  runId: string;
  baselineVersion: string;
  status: string;
  approvedBy?: string | null;
  approvedAt?: string | null;
}

export interface RecommendationDto {
  tone: 'success' | 'warning' | 'danger' | 'info' | string;
  title: string;
  message: string;
}

export interface AIAgentTestingRunCompare {
  left: RunComparisonSideDto;
  right: RunComparisonSideDto;
  deltas: RunComparisonDeltaDto[];
  summary: ComparisonSummaryDto;
  generatedAt: string;
}

export interface RunComparisonSideDto {
  runId: string;
  title?: string | null;
  agentName: string;
  status: string;
  verdict?: string | null;
  totalScore?: number | null;
  riskLevel?: string | null;
  durationMs?: number | null;
  totalTokens?: number | null;
  estimatedCostUsd?: number | null;
}

export interface RunComparisonDeltaDto {
  group: string;
  label: string;
  leftValue: string;
  rightValue: string;
  direction: string;
  severity: string;
  explanation: string;
}

export interface ComparisonSummaryDto {
  verdict: string;
  title: string;
  message: string;
  improved: number;
  degraded: number;
  unchanged: number;
}

export interface AIAgentTestingScenarioCatalog {
  packages: ScenarioPackageSummaryDto[];
  generatedAt: string;
}

export interface ScenarioPackageSummaryDto {
  id: string;
  code: string;
  title: string;
  version?: string | null;
  description?: string | null;
  status: string;
  scenarios: ScenarioSummaryDto[];
}

export interface ScenarioSummaryDto {
  id: string;
  code: string;
  title: string;
  agentName: string;
  activeVersionId?: string | null;
  activeVersion?: string | null;
  lastRunId?: string | null;
  lastVerdict?: string | null;
  lastRiskLevel?: string | null;
  baselineRunId?: string | null;
  runCount: number;
  successRate?: number | null;
  hasOracle: boolean;
}

export interface TestbenchRunDto {
  runId: string;
  agentName: string;
  scenarioVersionId: string;
  scenarioId: string;
  status: string;
  verdict?: string | null;
  progress?: number | null;
}

export interface TestbenchBaselineDto {
  id: string;
  agentName: string;
  scenarioId: string;
  scenarioVersionId: string;
  runId: string;
  baselineVersion: string;
  status: string;
}
