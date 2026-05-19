export interface ScenarioBuilderOption {
  value: string;
  label: string;
  description?: string | null;
}

export interface ScenarioBuilderAgentOption {
  id: string;
  name: string;
  description?: string | null;
  level?: string | null;
  category?: string | null;
  tags: string[];
}

export interface ScenarioBuilderModelOption {
  id: string;
  name: string;
  provider: string;
  available: boolean;
  inputUsdPerMillionTokens: number;
  outputUsdPerMillionTokens: number;
}

export interface ScenarioBuilderPromptVersionOption {
  id: string;
  label: string;
  active: boolean;
  status: string;
}

export interface ScenarioBuilderDatasetOption {
  id: string;
  packageCode: string;
  name: string;
  description?: string | null;
  sampleCount: number;
}

export interface ScenarioBuilderKnowledgeSourceOption {
  id: string;
  name: string;
  status?: string | null;
  description?: string | null;
}

export interface ScenarioBuilderPipelineStep {
  id?: string | null;
  runId?: string | null;
  stepKey: string;
  order: number;
  title: string;
  description?: string | null;
  status: 'PENDING' | 'RUNNING' | 'DONE' | 'FAILED' | 'SKIPPED' | string;
  colorToken?: string | null;
  badge?: string | null;
  startedAt?: string | null;
  finishedAt?: string | null;
  durationMs?: number | null;
  metrics?: Record<string, unknown>;
  errorMessage?: string | null;
}

export interface ScenarioBuilderWorkspaceResponse {
  agents: ScenarioBuilderAgentOption[];
  agentLevels: ScenarioBuilderOption[];
  models: ScenarioBuilderModelOption[];
  promptVersions: ScenarioBuilderPromptVersionOption[];
  datasets: ScenarioBuilderDatasetOption[];
  knowledgeSources: ScenarioBuilderKnowledgeSourceOption[];
  checkTypes: ScenarioBuilderOption[];
  qualityThresholdDefaults: {
    functional: number;
    regression: number;
    security: number;
    performance: number;
    rag: number;
    contract: number;
  };
  defaultPipelineSteps: ScenarioBuilderPipelineStep[];
  limits: {
    maxNameLength: number;
    maxGoalLength: number;
    maxSuccessCriteriaLength: number;
    maxExamples: number;
    maxParallelism: number;
  };
}

export interface ScenarioBuilderDraftRequest {
  draftId?: string | null;
  projectId?: string | null;
  packageCode?: string | null;
  name?: string;
  goal?: string;
  agentId?: string;
  agentLevel?: string;
  promptVersionId?: string;
  modelId?: string;
  datasetId?: string | null;
  knowledgeSourceId?: string | null;
  checkType?: string;
  qualityThreshold?: number;
  expectedJsonSchemaArtifactId?: string | null;
  expectedJsonSchemaName?: string;
  successCriteria?: string;
  requireHumanApproval?: boolean;
  saveArtifacts?: boolean;
  compareWithBaseline?: boolean;
  baselineId?: string | null;
  testDataConfig?: Record<string, unknown>;
  edgeCasesConfig?: Record<string, unknown>;
  negativeScenariosConfig?: Record<string, unknown>;
  loadRunConfig?: Record<string, unknown>;
  traceCheckConfig?: Record<string, unknown>;
  pipelineConfig?: Record<string, unknown>;
  createdBy?: string;
}

export interface ScenarioBuilderPreviewResponse {
  agentName: string;
  agentLevel?: string | null;
  modelName: string;
  datasetId?: string | null;
  datasetName: string;
  datasetSampleCount: number;
  knowledgeSourceName?: string | null;
  checkType: string;
  checkTypeLabel: string;
  qualityThresholdLabel: string;
  expectedJsonSchemaName: string;
  baselineLabel: string;
  effectiveParallelism: number;
  artifactRetentionPolicy: string;
  warnings: string[];
}

export interface ScenarioBuilderRisk {
  code: string;
  title: string;
  severity: 'LOW' | 'MEDIUM' | 'HIGH' | string;
  description: string;
}

export interface ScenarioBuilderEstimateResponse {
  currency: string;
  estimatedCostUsd: number;
  inputTokens: number;
  outputTokens: number;
  inputTokensCostUsd: number;
  outputTokensCostUsd: number;
  artifactStorageMb: number;
  artifactStorageCostUsd: number;
  otherOperationsCostUsd: number;
  totalDurationMinutes: number;
  dataPreparationMinutes: number;
  agentExecutionMinutes: number;
  validationMinutes: number;
  otherOperationsMinutes: number;
  risks: ScenarioBuilderRisk[];
}

export interface ScenarioBuilderDraftResponse extends ScenarioBuilderDraftRequest {
  draftId: string;
  status: string;
  createdAt?: string | null;
  updatedAt?: string | null;
  validation: {
    valid: boolean;
    errors: Array<{ field: string; message: string }>;
    warnings: string[];
  };
  preview: ScenarioBuilderPreviewResponse;
  estimate: ScenarioBuilderEstimateResponse;
  pipeline: ScenarioBuilderPipelineStep[];
}

export interface ScenarioBuilderLaunchResponse {
  draftId: string;
  runId: string;
  status: string;
  scorecardId?: string | null;
  inspectorUrl: string;
  dashboardUrl: string;
  steps: ScenarioBuilderPipelineStep[];
}
