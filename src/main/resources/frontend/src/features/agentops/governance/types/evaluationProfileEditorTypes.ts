import type {
  AgentOpsStatus,
  EvaluationModelScoringSettings,
  EvaluationModelValidationResponse,
  MetricGroupRuleRequest,
  MetricRuleRequest,
} from '../types';

export interface EvaluationProfilePolicySettings {
  tracingMode: string;
  evidencePolicy: string;
  costMode: string;
  maxCostPerRunUsd?: number | null;
  approvalLogic: string;
  hardGateAction: string;
  exclusions: string[];
  additionalSettings?: Record<string, unknown> | null;
}

export interface EvaluationProfilePresetDto {
  id: string;
  code: string;
  name: string;
  subtitle?: string | null;
  agentClass: string;
  domainCode: string;
  description?: string | null;
  icon?: string | null;
  color?: string | null;
  metricProfile?: string | null;
  recommendedMetricCodes: string[];
  requiredMetricCodes: string[];
  scenarioPackageCodes: string[];
  defaultPolicySettings: Record<string, unknown>;
  sortOrder: number;
}

export interface EvaluationProfileDraftDto {
  modelId?: string | null;
  modelVersionId?: string | null;
  projectId?: string | null;
  name: string;
  description?: string | null;
  status: AgentOpsStatus | string;
  version?: string | null;
  presetCode?: string | null;
  agentClass?: string | null;
  domainCode?: string | null;
  applicabilityScope?: string | null;
  responseLanguage?: string | null;
  formula?: string | null;
  verdictPassThreshold?: number | null;
  verdictWarnThreshold?: number | null;
  verdictFailThreshold?: number | null;
  verdictTargetThreshold?: number | null;
  verdictExcellentThreshold?: number | null;
  scoringSettings?: EvaluationModelScoringSettings | Record<string, unknown> | null;
  policySettings?: EvaluationProfilePolicySettings | null;
  updatedAt?: string | null;
}

export interface EvaluationProfileMetricEditorRow extends MetricRuleRequest {
  ruleId?: string | null;
  metricCode?: string | null;
  metricName?: string | null;
  metricDescription?: string | null;
  metricUnit?: string | null;
  metricDirection?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
  sourceType?: string | null;
  required?: boolean;
  requiredReason?: string | null;
}

export interface EvaluationProfileGroupEditorRow extends MetricGroupRuleRequest {
  ruleId?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
  groupDescription?: string | null;
  groupColor?: string | null;
  groupIcon?: string | null;
}

export interface EvaluationProfileScenarioPackageDto {
  id: string;
  code: string;
  name: string;
  domainCode?: string | null;
  description?: string | null;
  icon?: string | null;
  color?: string | null;
  scenarioCount: number;
  active: boolean;
  selected: boolean;
  required: boolean;
  sortOrder: number;
}

export interface EvaluationProfileConfigurationSummary {
  metricCount: number;
  includedMetricCount: number;
  requiredMetricCount: number;
  hardGateCount: number;
  scenarioPackageCount: number;
  scenarioSetCount: number;
  scenarioCount: number;
  totalMetricWeight?: number | null;
  totalGroupWeight?: number | null;
  weightsStatus?: string | null;
  thresholdsStatus?: string | null;
  approvalLogic?: string | null;
  tracingMode?: string | null;
  costMode?: string | null;
}

export interface EvaluationProfileExpectedVerdict {
  score?: number | null;
  label: string;
  sampleSize: number;
  distribution: Array<{
    verdict: string;
    count: number;
    percent: number;
  }>;
  warnings?: string[];
}

export interface EvaluationProfileEditorWorkspaceResponse {
  presets: EvaluationProfilePresetDto[];
  draft?: EvaluationProfileDraftDto | null;
  metrics: EvaluationProfileMetricEditorRow[];
  groups: EvaluationProfileGroupEditorRow[];
  scenarioPackages: EvaluationProfileScenarioPackageDto[];
  configurationSummary: EvaluationProfileConfigurationSummary;
  expectedVerdict?: EvaluationProfileExpectedVerdict | null;
  validation?: EvaluationModelValidationResponse | null;
  blockers: string[];
  warnings: string[];
  generatedAt: string;
}

export interface EvaluationProfileEditorWorkspaceQuery {
  projectId?: string;
  modelVersionId?: string;
  presetCode?: string;
}

export interface EvaluationProfileDraftSaveRequest {
  projectId?: string | null;
  name: string;
  description?: string | null;
  presetCode?: string | null;
  agentClass?: string | null;
  domainCode?: string | null;
  applicabilityScope?: string | null;
  responseLanguage?: string | null;
  metricRules?: MetricRuleRequest[];
  groupRules?: MetricGroupRuleRequest[];
  scenarioPackageIds?: string[];
  policySettings?: EvaluationProfilePolicySettings;
  versionParameters?: {
    formula?: string | null;
    verdictPassThreshold?: number | null;
    verdictWarnThreshold?: number | null;
    verdictFailThreshold?: number | null;
    verdictTargetThreshold?: number | null;
    verdictExcellentThreshold?: number | null;
    normalizationConfig?: Record<string, unknown>;
  };
  updatedBy?: string;
}
