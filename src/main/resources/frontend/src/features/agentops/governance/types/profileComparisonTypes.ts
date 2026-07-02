export interface EvaluationProfileComparisonQuery {
  projectId?: string;
  modelVersionIds: string[];
  baselineModelVersionId?: string;
  runId?: string;
  environment?: string;
  differencesOnly?: boolean;
  includeInactive?: boolean;
}

export interface EvaluationProfileComparisonBadgeDto {
  label: string;
  tone?: 'positive' | 'warning' | 'negative' | 'info' | 'neutral' | string | null;
}

export interface EvaluationProfileComparisonProfileCardDto {
  modelId: string;
  modelVersionId: string;
  profileCode?: string | null;
  name: string;
  description?: string | null;
  domainCode?: string | null;
  version?: string | null;
  status?: string | null;
  baseline: boolean;
  selected: boolean;
  baseProfile: boolean;
  supportedAgentTypes: string[];
  tone?: string | null;
  icon?: string | null;
  badges: EvaluationProfileComparisonBadgeDto[];
}

export interface EvaluationProfileComparisonCellDto {
  modelVersionId: string;
  value?: unknown;
  displayValue?: string | null;
  numericValue?: number | null;
  deltaFromBaseline?: number | null;
  deltaDisplayValue?: string | null;
  deltaDirection?: 'positive' | 'negative' | 'neutral' | string | null;
  severity?: string | null;
  badges: EvaluationProfileComparisonBadgeDto[];
  explanation?: string | null;
}

export interface EvaluationProfileComparisonRowDto {
  code: string;
  label: string;
  helpText?: string | null;
  unit?: string | null;
  valueType?: string | null;
  different: boolean;
  important: boolean;
  cells: EvaluationProfileComparisonCellDto[];
}

export interface EvaluationProfileComparisonSectionDto {
  code: string;
  title: string;
  description?: string | null;
  rows: EvaluationProfileComparisonRowDto[];
}

export interface EvaluationProfileComparisonKeyDifferenceDto {
  code: string;
  title: string;
  description?: string | null;
  tone?: string | null;
  icon?: string | null;
  modelVersionId?: string | null;
  metricCodes: string[];
}

export interface EvaluationProfileComparisonRunExampleDto {
  runId?: string | null;
  scorecardId?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  scenario?: string | null;
  scenarioPackage?: string | null;
  provider?: string | null;
  modelName?: string | null;
  startedAt?: string | null;
  durationMs?: number | null;
  costUsd?: number | null;
  tags: string[];
  detailsUrl?: string | null;
}

export interface EvaluationProfileComparisonScoreChipDto {
  code: string;
  label: string;
  value?: number | null;
  displayValue?: string | null;
  tone?: string | null;
}

export interface EvaluationProfileComparisonHardGateDto {
  code?: string | null;
  label?: string | null;
  passed: boolean;
  action?: string | null;
  tone?: string | null;
  reason?: string | null;
}

export interface EvaluationProfileComparisonMetricDeltaDto {
  metricCode: string;
  metricName?: string | null;
  unit?: string | null;
  value?: number | null;
  displayValue?: string | null;
  deltaFromBaseline?: number | null;
  deltaDisplayValue?: string | null;
  deltaDirection?: string | null;
}

export interface EvaluationProfileComparisonProfileScoreDto {
  modelVersionId: string;
  totalScore?: number | null;
  verdict?: string | null;
  verdictLabel?: string | null;
  statusTone?: string | null;
  confidence?: number | null;
  chips: EvaluationProfileComparisonScoreChipDto[];
  hardGates: EvaluationProfileComparisonHardGateDto[];
  keyMetricDeltas: EvaluationProfileComparisonMetricDeltaDto[];
}

export interface EvaluationProfileComparisonRecommendedProfileDto {
  modelVersionId?: string | null;
  title?: string | null;
  reason?: string | null;
  supportingMetricCodes: string[];
}

export interface EvaluationProfileComparisonResponse {
  generatedAt: string;
  projectId?: string | null;
  baselineModelVersionId: string;
  environment?: string | null;
  differencesOnly: boolean;
  profiles: EvaluationProfileComparisonProfileCardDto[];
  sections: EvaluationProfileComparisonSectionDto[];
  keyDifferences: EvaluationProfileComparisonKeyDifferenceDto[];
  runExample?: EvaluationProfileComparisonRunExampleDto | null;
  scores: EvaluationProfileComparisonProfileScoreDto[];
  recommendation?: EvaluationProfileComparisonRecommendedProfileDto | null;
  warnings: string[];
}
