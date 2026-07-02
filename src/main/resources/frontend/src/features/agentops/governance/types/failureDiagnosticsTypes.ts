import type { RunInspectorQuery } from '../types';

export interface FailureDiagnosticsQuery extends RunInspectorQuery {
  selectedStepCode?: string;
}

export interface FailureDiagnosticsHeader {
  runId: string;
  displayRunId?: string | null;
  projectId?: string | null;
  scorecardId?: string | null;
  modelVersionId?: string | null;
  status?: string | null;
  verdict?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  scenario?: string | null;
  modelName?: string | null;
  environment?: string | null;
  startedAt?: string | null;
  durationMs?: number | null;
  triggeredBy?: string | null;
  commitSha?: string | null;
  commitUrl?: string | null;
}

export interface FailureDiagnosticsResponse {
  header: FailureDiagnosticsHeader;
  navigation: {
    inspectorPath?: string | null;
    reviewDetailsPath?: string | null;
    evaluationPanelPath?: string | null;
    lineagePath?: string | null;
    supportQualityPath?: string | null;
  };
  testCase: {
    scenarioId?: string | null;
    testCaseId?: string | null;
    title?: string | null;
    description?: string | null;
    packageCode?: string | null;
    packageName?: string | null;
    userInput?: string | null;
    inputPayload?: Record<string, unknown> | null;
    expectedOutcome?: Record<string, unknown> | null;
    riskTags: string[];
  };
  resultSummary: {
    stepsExecuted: number;
    stepsTotal: number;
    assertionsPassed: number;
    assertionsFailed: number;
    assertionsTotal: number;
    scorePercent?: number | null;
    severity?: string | null;
    severityLabel?: string | null;
    verdict?: string | null;
  };
  failureReason: {
    title?: string | null;
    summary?: string | null;
    category?: string | null;
    source?: string | null;
    metricCode?: string | null;
    signalCode?: string | null;
    assertionCode?: string | null;
  };
  status: {
    status?: string | null;
    firstFailure?: string | null;
    failedAssertions: string[];
    badgeTone?: string | null;
  };
  failedStep: {
    stepCode?: string | null;
    stepTitle?: string | null;
    status?: string | null;
    userInput?: string | null;
    expected?: FailureDiagnosticsTextBlock | null;
    actual?: FailureDiagnosticsTextBlock | null;
    assertion?: FailureDiagnosticsAssertion | null;
    diff?: FailureDiagnosticsDiff | null;
    traceRefs: FailureDiagnosticsTraceRef[];
  };
  rootCause: {
    likelyRootCause?: string | null;
    confidence?: string | null;
    contributingFactors: FailureDiagnosticsRootCauseFactor[];
    recommendations: FailureDiagnosticsRecommendation[];
    retrievedDocuments: FailureDiagnosticsRetrievedDocument[];
  };
  logsTrace: {
    lines: FailureDiagnosticsLogLine[];
    total: number;
    truncated: boolean;
  };
  stackTrace: {
    errorType?: string | null;
    message?: string | null;
    frames: string[];
    traceEventId?: string | null;
    available: boolean;
  };
  relatedFailures: FailureDiagnosticsRelatedFailure[];
  retryOptions: {
    retryFrom: FailureDiagnosticsOption[];
    retryMode: FailureDiagnosticsOption[];
    defaults?: {
      retryFrom?: string | null;
      retryMode?: string | null;
    } | null;
    canRetry: boolean;
    disabledReason?: string | null;
  };
  pageMeta: {
    generatedAt?: string | null;
    includeTracePayload: boolean;
    relatedFailureCount: number;
    logLineCount: number;
    stackTraceAvailable: boolean;
    warnings: string[];
  };
}

export interface FailureDiagnosticsTextBlock {
  title?: string | null;
  text?: string | null;
  tone?: string | null;
  payload?: Record<string, unknown> | null;
}

export interface FailureDiagnosticsAssertion {
  code?: string | null;
  title?: string | null;
  status?: string | null;
  severity?: string | null;
  expected?: string | null;
  actual?: string | null;
  metricCode?: string | null;
  signalCode?: string | null;
}

export interface FailureDiagnosticsDiff {
  chunks: Array<{
    type: 'equal' | 'removed' | 'added' | 'changed' | string;
    text: string;
    oldStart: number;
    oldLines: number;
    newStart: number;
    newLines: number;
  }>;
  expectedText?: string | null;
  actualText?: string | null;
  mode?: string | null;
}

export interface FailureDiagnosticsTraceRef {
  traceEventId?: string | null;
  eventType?: string | null;
  name?: string | null;
  status?: string | null;
  offsetMs?: number | null;
}

export interface FailureDiagnosticsRootCauseFactor {
  code?: string | null;
  label?: string | null;
  evidence?: string | null;
  severity?: string | null;
  traceEventId?: string | null;
}

export interface FailureDiagnosticsRecommendation {
  code?: string | null;
  title?: string | null;
  description?: string | null;
  priority?: string | null;
  metricCode?: string | null;
  signalCode?: string | null;
  expectedImpact?: number | null;
}

export interface FailureDiagnosticsRetrievedDocument {
  documentId?: string | null;
  title?: string | null;
  version?: string | null;
  status?: string | null;
  similarityScore?: number | null;
  reranked?: boolean | null;
  traceEventId?: string | null;
}

export interface FailureDiagnosticsLogLine {
  timestamp?: string | null;
  offsetMs?: number | null;
  level?: string | null;
  message?: string | null;
  status?: string | null;
  eventType?: string | null;
  traceEventId?: string | null;
}

export interface FailureDiagnosticsRelatedFailure {
  runId: string;
  displayRunId?: string | null;
  testCaseId?: string | null;
  testCaseTitle?: string | null;
  failedStep?: string | null;
  failureReason?: string | null;
  date?: string | null;
  environment?: string | null;
  status?: string | null;
  diagnosticsPath?: string | null;
}

export interface FailureDiagnosticsOption {
  value: string;
  label: string;
  description?: string | null;
  disabled: boolean;
}

export interface FailureDiagnosticsRetryRequest {
  retryFrom: 'failed_scenario' | 'entire_run' | string;
  mode: 'same_configuration' | 'latest_model_version' | 'latest_scenario_definition' | string;
  createdBy?: string;
}

export interface FailureDiagnosticsRetryResponse {
  runId: string;
  status?: string | null;
  scorecardId?: string | null;
  diagnosticsPath?: string | null;
}
