export type ScenarioLifecycleStatus = 'generated' | 'draft' | 'favorite' | 'archived' | 'approved' | 'published';

export interface ScenarioOption {
  value: string;
  label: string;
  description?: string | null;
}

export interface ScenarioAgentOption {
  id: string;
  name: string;
  description?: string | null;
  level?: string | null;
  category?: string | null;
  tags?: string[];
}

export interface ScenarioKnowledgeSourceOption {
  id: string;
  name: string;
  status?: string | null;
  description?: string | null;
}

export interface ScenarioGenerationPreset {
  id?: string | null;
  projectId?: string | null;
  name: string;
  description?: string | null;
  settings: Record<string, unknown>;
  defaultPreset: boolean;
  createdBy?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface ScenarioGeneratorWorkspace {
  agents: ScenarioAgentOption[];
  domains: ScenarioOption[];
  knowledgeSources: ScenarioKnowledgeSourceOption[];
  checkTypes: ScenarioOption[];
  generationLevels: ScenarioOption[];
  languages: ScenarioOption[];
  presets: ScenarioGenerationPreset[];
  defaults: {
    checkTypes: string[];
    generationLevel: string;
    scenarioCount: number;
    creativity: number;
    language: string;
    additionalSettings?: Record<string, unknown>;
  };
  limits: {
    minScenarioCount: number;
    maxScenarioCount: number;
    maxGoalLength: number;
    maxSelectedKnowledgeSources: number;
  };
}

export interface ScenarioGeneratorContext {
  selectedAgent: {
    id: string;
    name: string;
    version?: string | null;
    level?: string | null;
    description?: string | null;
    tags?: string[];
  };
  testingGoal: {
    title: string;
    description?: string | null;
    editable: boolean;
  };
  domain: {
    code: string;
    name: string;
    channels: string[];
    segments: string[];
  };
  knowledgeSources: {
    totalSources: number;
    activeSources: number;
    selectedSourceIds: string[];
    sourceNames: string[];
    status: string;
  };
  defectHistory: {
    openCount: number;
    criticalCount: number;
    periodLabel: string;
  };
  recentRuns: {
    totalRuns: number;
    successRate: number;
    trend: number[];
  };
  risks: {
    highCount: number;
    mediumCount: number;
    summary?: string | null;
  };
  generatedAt: string;
}

export interface ScenarioGenerationRequest {
  projectId?: string | null;
  agentId: string;
  goal: string;
  domainCode?: string | null;
  domainName?: string | null;
  knowledgeSourceIds: string[];
  checkTypes: string[];
  generationLevel: string;
  scenarioCount: number;
  creativity: number;
  language: string;
  presetId?: string | null;
  feedback?: string | null;
  reviewMode?: boolean;
  qualityGateEnabled?: boolean;
  dryRun?: boolean;
  maxCostUsd?: number | null;
  includePromptPreview?: boolean;
  createdBy?: string | null;
}

export interface ScenarioGenerationEstimate {
  currency: string;
  estimatedCostUsd: number;
  estimatedDurationMinutes: number;
  estimatedScenarioCount: number;
  riskLevel: 'low' | 'medium' | 'high' | string;
  warnings: string[];
}

export interface ScenarioGenerationRun {
  generationRunId: string;
  status: string;
  progressPercent: number;
  scenarioCountGenerated: number;
  estimatedCostUsd?: number | null;
  estimatedPromptTokens?: number | null;
  estimatedCompletionTokens?: number | null;
  promptTemplateVersion?: string | null;
  generationConfigVersion?: string | null;
  dryRun?: boolean;
  catalogUrl?: string | null;
  message?: string | null;
  startedAt?: string | null;
  completedAt?: string | null;
}

export interface ScenarioGenerationPreview {
  estimate: ScenarioGenerationEstimate;
  readinessStatus: string;
  readyToGenerate: boolean;
  warnings: string[];
  blockers: string[];
  contextNotes: string[];
  promptTemplateVersion?: string | null;
  generationConfigVersion?: string | null;
  promptPreview?: string | null;
}

export interface ScenarioGenerationProgress {
  generationRunId: string;
  status: string;
  progressPercent: number;
  currentStep?: string | null;
  createdScenarioCount: number;
  estimatedTotalScenarioCount: number;
  estimatedCostUsd?: number | null;
  promptTemplateVersion?: string | null;
  generationConfigVersion?: string | null;
  message?: string | null;
  updatedAt?: string | null;
}

export interface GeneratedScenarioMetric {
  code?: string | null;
  label?: string | null;
  description?: string | null;
}

export interface GeneratedScenarioCriterion {
  label?: string | null;
  threshold?: number | null;
  required?: boolean | null;
  unit?: string | null;
}

export interface GeneratedScenarioSourceRef {
  type?: string | null;
  id?: string | null;
  label?: string | null;
}

export interface GeneratedScenarioSimilarity {
  scenarioId?: string | null;
  packageScenarioId?: string | null;
  score?: number | null;
  reason?: string | null;
}

export interface GeneratedScenarioReview {
  qualityScore?: number | null;
  qualityStatus?: string | null;
  warnings: string[];
  blockingIssues: string[];
  recommendations: string[];
  readyToPublish: boolean;
  history?: GeneratedScenarioReviewEvent[];
}

export interface GeneratedScenarioReviewEvent {
  status?: string | null;
  manualApprovalStatus?: string | null;
  comment?: string | null;
  reviewerId?: string | null;
  reviewedAt?: string | null;
}

export interface GeneratedScenarioTrace {
  promptTemplateVersion?: string | null;
  generationConfigVersion?: string | null;
  feedback?: string | null;
  qualityGateMode?: string | null;
  evidenceLabels: string[];
}

export interface GeneratedScenarioCard {
  id: string;
  generationRunId: string;
  packageScenarioId?: string | null;
  agentId: string;
  agentName?: string | null;
  agentLevel?: string | null;
  title: string;
  description?: string | null;
  scenarioType: string;
  priority: string;
  lifecycleStatus: ScenarioLifecycleStatus | string;
  confidenceScore: number;
  confidenceLabel?: string | null;
  duplicateScore?: number | null;
  duplicateCount: number;
  coverageDeltaPercent?: number | null;
  estimatedCostUsd?: number | null;
  estimatedDurationSeconds?: number | null;
  requiresHumanApproval: boolean;
  manualApprovalStatus?: string | null;
  inputPayload: Record<string, unknown>;
  expectedOutcome: Record<string, unknown>;
  checkedMetrics: GeneratedScenarioMetric[];
  passCriteria: GeneratedScenarioCriterion[];
  negativeVariantsCount: number;
  edgeCasesCount: number;
  tags: string[];
  riskTags: string[];
  sourceRefs: GeneratedScenarioSourceRef[];
  similarities: GeneratedScenarioSimilarity[];
  review?: GeneratedScenarioReview | null;
  generationTrace?: GeneratedScenarioTrace | null;
  sortScore?: number | null;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface GeneratedScenarioDetails {
  scenario: GeneratedScenarioCard;
  similarities: GeneratedScenarioSimilarity[];
  recommendations: string[];
}

export interface ScenarioColumnSettings {
  confidence: boolean;
  duplicates: boolean;
  coverage: boolean;
  estimate: boolean;
  input: boolean;
  expected: boolean;
  metrics: boolean;
  criteria: boolean;
  tags: boolean;
  trace: boolean;
}

export interface ScenarioCatalogBreakdown {
  code: string;
  label: string;
  count: number;
  percent: number;
}

export interface ScenarioCatalogSummary {
  generated: number;
  draft: number;
  favorite: number;
  archived: number;
  approved: number;
  published: number;
  total: number;
  coverageByType?: ScenarioCatalogBreakdown[];
  riskCoverage?: ScenarioCatalogBreakdown[];
  sourceCoverage?: ScenarioCatalogBreakdown[];
}

export interface ScenarioCatalog {
  summary: ScenarioCatalogSummary;
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  items: GeneratedScenarioCard[];
}

export interface ScenarioCatalogParams {
  projectId?: string | null;
  agentId?: string | null;
  generationRunId?: string | null;
  tab?: string;
  query?: string;
  checkType?: string;
  confidence?: string;
  duplicates?: string;
  coverage?: string;
  cost?: string;
  requiresManualApproval?: string;
  sort?: string;
  direction?: string;
  page?: number;
  size?: number;
}

export interface ScenarioSelectionRunRequest {
  projectId?: string | null;
  agentId?: string | null;
  scenarioIds: string[];
  modelVersionId?: string | null;
  environment?: string | null;
  language?: string | null;
  modelName?: string | null;
  temperature?: number | null;
  createdBy?: string | null;
}

export interface ScenarioSelectionRun {
  runId: string;
  status: string;
  scorecardId?: string | null;
  inspectorUrl?: string | null;
  dashboardUrl?: string | null;
  scenarioCount: number;
}

export interface ScenarioBulkStatusUpdateRequest {
  scenarioIds: string[];
  lifecycleStatus: string;
  manualApprovalStatus?: string | null;
  comment?: string | null;
}

export interface ScenarioBulkStatusUpdateResponse {
  requested: number;
  updated: number;
  items: GeneratedScenarioCard[];
}
