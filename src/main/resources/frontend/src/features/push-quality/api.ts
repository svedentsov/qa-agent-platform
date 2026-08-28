import { api } from '../../api';
import {
  PUSH_QUALITY_PAGE_LIMITS,
  pushQualityOperationEndpoint,
  pushQualityOperationPath,
} from './pushQualityApiContract.generated';
import {
  cancelPushEvaluationV1,
  cancelPushRowEvaluationV1,
  comparePushEvaluationRunsV1,
  createCorrectedPushExportV1,
  createCorrectedPushRunV1,
  createPushRowEvaluationV1,
  deletePushEvaluationV1,
  getPushEvaluationDraftPreviewV1,
  getPushEvaluationRowsV1,
  getPushEvaluationStatusV1,
  getPushDashboardV1,
  getPushExportStatusV1,
  getPushMetricTrendsV1,
  getPushRowDetailV1,
  getPushScoreExplanationV1,
  getPushSemanticExchangeV1,
  pausePushEvaluationV1,
  rescorePushEvaluationV1,
  resumePushEvaluationV1,
  retryPushEvaluationV1,
  retryPushRowEvaluationV1,
  reviewPushRowV1,
  startPushEvaluationV1,
} from './pushQualityAuditApi';
import type {
  PushScoreExplanationV1,
  PushSemanticExchangeV1,
} from './pushQualityAuditApiContract.generated';
import type {
  PushCompareResponse,
  PushCorrectedExportCreated,
  PushCorrectedRunCreated,
  PushDashboardResponse,
  PushEvaluationProfile,
  PushEvaluationHistoryResponse,
  PushEvaluationResponse,
  PushEvaluationRowsResponse,
  PushEvaluatorResultSummary,
  PushEvaluatorRowsPage,
  PushAllEvaluatorRowsFilters,
  PushAllEvaluatorRowsPage,
  PushEvaluatorTriageMatrixPage,
  PushAllEvaluatorRowsSortField,
  PushAllEvaluatorRowsSortOrder,
  PushPreflight,
  PushExportDownload,
  PushExportStatus,
  PushOperationalDashboardResponse,
  PushBanditReadiness,
  PushIncrementalLiftReport,
  PushOfflinePolicyEvaluationReport,
  PushOfflinePolicyEvaluationRequest,
  PushOutcomeType,
  PushPersonalizationAction,
  PushPersonalizationActionMetadata,
  PushPersonalizationActionSummary,
  PushPersonalizationDecision,
  PushPersonalizationExperiment,
  PushPersonalizationExperimentPayload,
  PushPersonalizationExperimentSummary,
  PushPersonalizationOutcomeEvent,
  PushPersonalizationSendEvent,
  PushProjectOption,
  PushReferenceSnapshotSummary,
  PushReferenceSnapshot,
  PublishPushReferenceSnapshotRequest,
  PushReviewAction,
  PushReviewResult,
  PushRowDetail,
  PushRowEvaluationCreated,
  PushRowEvaluationRequest,
  PushRowFilters,
  PushRunCommandResponse,
  PushSendEventType,
  PushShuffleTestReport,
  PushTrendResponse,
  PushUserContextPayload,
  PushUserContextSnapshot,
  PushUserContextSummary,
  StartPushEvaluationRequest,
} from './types';
import type {
  PushQualityCalendarResponse,
  PushProblemAssociationOccurrencesResponse,
  PushProblemAssociationsResponse,
  PushScoreExplanation,
  PushSemanticExchange,
} from './pushQualityApiContract.generated';

export type PushQualityCalendarFilters = {
  windowDays: 7 | 30 | 90;
  timeZone: string;
  runScope: 'batch' | 'all' | 'corrections';
  metric:
    | 'overall-score'
    | 'review-block-rate'
    | 'near-duplicate-rate'
    | 'execution-completeness';
};

export const getPushQualityCalendar = async (
  projectId: string,
  filters: PushQualityCalendarFilters,
): Promise<PushQualityCalendarResponse> => {
  const endpoint = pushQualityOperationEndpoint(
    'getPushQualityCalendar',
    { projectId },
  );
  const response = await api.get<PushQualityCalendarResponse>(endpoint, {
    params: filters,
  });
  return response.data;
};

export type PushAuditProfileOption = PushEvaluationProfile & {
  apiVersion: 'v1';
};

const errorMessage = async (response: Response): Promise<string> => {
  const body = await response.text();
  if (!body) return `HTTP ${response.status}`;
  try {
    const parsed = JSON.parse(body) as Record<string, unknown>;
    for (const field of ['detail', 'message', 'error', 'title']) {
      const value = parsed[field];
      if (typeof value === 'string' && value.trim()) return value.trim();
    }
  } catch {
    return body;
  }
  return body;
};

export type TokenCosts = {
  inputCostPer1k: number;
  outputCostPer1k: number;
};

export const getTokenCosts = async (): Promise<TokenCosts> => {
  const response = await api.get<TokenCosts>('/tms/token-costs');
  return response.data;
};

export const listPushEvaluationProjects = async (): Promise<PushProjectOption[]> => {
  const response = await api.get<PushProjectOption[]>(
    pushQualityOperationEndpoint('listPushQualityProjects'),
  );
  return response.data;
};

export const listPushEvaluationProfiles = async (
  projectId: string,
): Promise<PushAuditProfileOption[]> => {
  const response = await api.get<PushEvaluationProfile[]>(
    pushQualityOperationEndpoint('listPushEvaluationProfiles', { projectId }),
  );
  return response.data.map(profile => ({ ...profile, apiVersion: 'v1' }));
};

export const listPushReferenceSnapshots = async (
  projectId: string,
): Promise<PushReferenceSnapshotSummary[]> => {
  const response = await api.get<PushReferenceSnapshotSummary[]>(
    `/projects/${encodeURIComponent(projectId)}`
      + '/push-quality/reference-snapshots',
  );
  return response.data;
};

export const getPushReferenceSnapshot = async (
  projectId: string,
  snapshotId: string,
): Promise<PushReferenceSnapshot> => {
  const response = await api.get<PushReferenceSnapshot>(
    `/projects/${encodeURIComponent(projectId)}`
      + `/push-quality/reference-snapshots/${encodeURIComponent(snapshotId)}`,
  );
  return response.data;
};

export const publishPushReferenceSnapshot = async (
  projectId: string,
  request: PublishPushReferenceSnapshotRequest,
): Promise<PushReferenceSnapshot> => {
  const response = await api.post<PushReferenceSnapshot>(
    `/projects/${encodeURIComponent(projectId)}`
      + '/push-quality/reference-snapshots',
    request,
  );
  return response.data;
};

const personalizationPath = (projectId: string): string => (
  `/projects/${encodeURIComponent(projectId)}`
  + '/push-quality/personalization'
);

export const listPushUserContexts = async (
  projectId: string,
): Promise<PushUserContextSummary[]> => {
  const response = await api.get<PushUserContextSummary[]>(
    `${personalizationPath(projectId)}/contexts?limit=100`,
  );
  return response.data;
};

export const getPushUserContext = async (
  projectId: string,
  contextId: string,
): Promise<PushUserContextSnapshot> => {
  const response = await api.get<PushUserContextSnapshot>(
    `${personalizationPath(projectId)}/contexts/`
      + encodeURIComponent(contextId),
  );
  return response.data;
};

export const publishPushUserContext = async (
  projectId: string,
  request: {
    subjectKeyHash: string;
    payload: PushUserContextPayload;
    expiresAt: string;
  },
): Promise<PushUserContextSnapshot> => {
  const response = await api.post<PushUserContextSnapshot>(
    `${personalizationPath(projectId)}/contexts`,
    request,
  );
  return response.data;
};

export const listPushPersonalizationActions = async (
  projectId: string,
): Promise<PushPersonalizationActionSummary[]> => {
  const response = await api.get<PushPersonalizationActionSummary[]>(
    `${personalizationPath(projectId)}/actions?limit=100`,
  );
  return response.data;
};

export const getPushPersonalizationAction = async (
  projectId: string,
  actionId: string,
): Promise<PushPersonalizationAction> => {
  const response = await api.get<PushPersonalizationAction>(
    `${personalizationPath(projectId)}/actions/`
      + encodeURIComponent(actionId),
  );
  return response.data;
};

export const registerPushPersonalizationAction = async (
  projectId: string,
  request: {
    actionRef: string;
    rowEvaluationId: string;
    metadata: PushPersonalizationActionMetadata;
  },
): Promise<PushPersonalizationAction> => {
  const response = await api.post<PushPersonalizationAction>(
    `${personalizationPath(projectId)}/actions`,
    request,
  );
  return response.data;
};

export const listPushPersonalizationExperiments = async (
  projectId: string,
): Promise<PushPersonalizationExperimentSummary[]> => {
  const response = await api.get<PushPersonalizationExperimentSummary[]>(
    `${personalizationPath(projectId)}/experiments?limit=100`,
  );
  return response.data;
};

export const getPushPersonalizationExperiment = async (
  projectId: string,
  experimentId: string,
): Promise<PushPersonalizationExperiment> => {
  const response = await api.get<PushPersonalizationExperiment>(
    `${personalizationPath(projectId)}/experiments/`
      + encodeURIComponent(experimentId),
  );
  return response.data;
};

export const publishPushPersonalizationExperiment = async (
  projectId: string,
  payload: PushPersonalizationExperimentPayload,
): Promise<PushPersonalizationExperiment> => {
  const response = await api.post<PushPersonalizationExperiment>(
    `${personalizationPath(projectId)}/experiments`,
    { payload },
  );
  return response.data;
};

export const createPushPersonalizationDecision = async (
  projectId: string,
  contextSnapshotId: string,
  experimentId: string,
  idempotencyKey: string,
): Promise<PushPersonalizationDecision> => {
  const response = await api.post<PushPersonalizationDecision>(
    `${personalizationPath(projectId)}/decisions`,
    { contextSnapshotId, experimentId },
    { headers: { 'Idempotency-Key': idempotencyKey } },
  );
  return response.data;
};

export const getPushPersonalizationDecision = async (
  projectId: string,
  decisionId: string,
): Promise<PushPersonalizationDecision> => {
  const response = await api.get<PushPersonalizationDecision>(
    `${personalizationPath(projectId)}/decisions/`
      + encodeURIComponent(decisionId),
  );
  return response.data;
};

export const recordPushPersonalizationSendEvent = async (
  projectId: string,
  decisionId: string,
  request: {
    eventType: PushSendEventType;
    providerReferenceHash: string | null;
    occurredAt: string;
  },
  idempotencyKey: string,
): Promise<PushPersonalizationSendEvent> => {
  const response = await api.post<PushPersonalizationSendEvent>(
    `${personalizationPath(projectId)}/decisions/`
      + `${encodeURIComponent(decisionId)}/send-events`,
    request,
    { headers: { 'Idempotency-Key': idempotencyKey } },
  );
  return response.data;
};

export const recordPushPersonalizationOutcome = async (
  projectId: string,
  decisionId: string,
  request: {
    sendEventId: string | null;
    outcomeType: PushOutcomeType;
    value: number | null;
    occurredAt: string;
  },
  idempotencyKey: string,
): Promise<PushPersonalizationOutcomeEvent> => {
  const response = await api.post<PushPersonalizationOutcomeEvent>(
    `${personalizationPath(projectId)}/decisions/`
      + `${encodeURIComponent(decisionId)}/outcomes`,
    request,
    { headers: { 'Idempotency-Key': idempotencyKey } },
  );
  return response.data;
};

export const getPushPersonalizationShuffleTest = async (
  projectId: string,
  experimentId: string,
): Promise<PushShuffleTestReport> => {
  const response = await api.get<PushShuffleTestReport>(
    `${personalizationPath(projectId)}/experiments/`
      + `${encodeURIComponent(experimentId)}/shuffle-test`
      + '?permutations=1000',
  );
  return response.data;
};

export const getPushIncrementalLift = async (
  projectId: string,
  experimentId: string,
  outcomeType: PushOutcomeType,
): Promise<PushIncrementalLiftReport> => {
  const query = new URLSearchParams({ outcomeType });
  const response = await api.get<PushIncrementalLiftReport>(
    `${personalizationPath(projectId)}/experiments/`
      + `${encodeURIComponent(experimentId)}/lift?${query}`,
  );
  return response.data;
};

export const evaluatePushOfflinePolicy = async (
  projectId: string,
  request: PushOfflinePolicyEvaluationRequest,
): Promise<PushOfflinePolicyEvaluationReport> => {
  const response = await api.post<PushOfflinePolicyEvaluationReport>(
    `${personalizationPath(projectId)}/offline-policy-evaluations`,
    request,
  );
  return response.data;
};

export const getPushBanditReadiness = async (
  projectId: string,
  experimentId: string,
): Promise<PushBanditReadiness> => {
  const response = await api.get<PushBanditReadiness>(
    `${personalizationPath(projectId)}/experiments/`
      + `${encodeURIComponent(experimentId)}/bandit-readiness`,
  );
  return response.data;
};

class PushEvaluationHistorySchemaError extends Error {
  constructor() {
    super('Push evaluation history response does not match its schema');
    this.name = 'PushEvaluationHistorySchemaError';
  }
}

const validatedPushEvaluationHistory = (
  value: unknown,
): PushEvaluationHistoryResponse => {
  if (typeof value !== 'object' || value === null) {
    throw new PushEvaluationHistorySchemaError();
  }
  const candidate = value as Record<string, unknown>;
  const validInteger = (field: string, minimum: number): boolean =>
    Number.isInteger(candidate[field])
    && Number(candidate[field]) >= minimum;
  if (
    typeof candidate.projectId !== 'string'
    || !validInteger('page', 0)
    || !validInteger('size', 1)
    || !validInteger('totalItems', 0)
    || !validInteger('totalPages', 0)
    || !Array.isArray(candidate.items)
    || candidate.items.some(item => (
      typeof item !== 'object'
      || item === null
      || typeof (item as Record<string, unknown>).runId !== 'string'
      || typeof (item as Record<string, unknown>).createdAt !== 'string'
    ))
  ) {
    throw new PushEvaluationHistorySchemaError();
  }
  return value as PushEvaluationHistoryResponse;
};

export const listPushEvaluationHistory = async (
  projectId: string,
  page: number = 0,
  size: number = PUSH_QUALITY_PAGE_LIMITS.history.serverDefault,
): Promise<PushEvaluationHistoryResponse> => {
  const targetCount = (page + 1) * size;
  const collect = async (
    loader: (
      sourcePage: number,
      sourceSize: number,
    ) => Promise<PushEvaluationHistoryResponse>,
  ): Promise<{
    items: PushEvaluationHistoryResponse['items'];
    totalItems: number;
    first: PushEvaluationHistoryResponse;
  }> => {
    const chunkSize = Math.min(
      PUSH_QUALITY_PAGE_LIMITS.history.max,
      Math.max(size, targetCount),
    );
    const items: PushEvaluationHistoryResponse['items'] = [];
    let sourcePage = 0;
    let first: PushEvaluationHistoryResponse | null = null;
    let totalItems = 0;
    do {
      const response = validatedPushEvaluationHistory(
        await loader(sourcePage, chunkSize),
      );
      first ??= response;
      totalItems = response.totalItems;
      items.push(...response.items);
      sourcePage += 1;
      if (response.items.length === 0) break;
    } while (items.length < Math.min(totalItems, targetCount));
    return { items, totalItems, first: first! };
  };
  const v1 = await collect(async (sourcePage, sourceSize) => {
    const query = new URLSearchParams({
      page: String(sourcePage),
      size: String(sourceSize),
    });
    const response = await api.get<PushEvaluationHistoryResponse>(
      `${pushQualityOperationEndpoint(
        'listPushEvaluationHistory',
        { projectId },
      )}?${query}`,
    );
    return response.data;
  });
  const items = v1.items
    .map(item => ({
      ...item,
      apiVersion: 'v1' as const,
      projectId,
    }))
    .slice(page * size, targetCount);
  return {
    projectId,
    page,
    size,
    totalItems: v1.totalItems,
    totalPages: Math.ceil(v1.totalItems / size),
    items,
  };
};

export const listPushEvaluationHistoryAcrossProjects = async (
  projects: readonly PushProjectOption[],
  page: number = 0,
  size: number = PUSH_QUALITY_PAGE_LIMITS.history.serverDefault,
): Promise<PushEvaluationHistoryResponse> => {
  if (projects.length === 0) {
    return {
      projectId: 'all',
      page,
      size,
      totalItems: 0,
      totalPages: 0,
      items: [],
      failedProjectIds: [],
    };
  }

  const targetCount = (page + 1) * size;
  const loaded: PushEvaluationHistoryResponse[] = [];
  const failedProjectIds: string[] = [];
  const concurrency = 6;

  for (let offset = 0; offset < projects.length; offset += concurrency) {
    const batch = projects.slice(offset, offset + concurrency);
    const results = await Promise.allSettled(batch.map(async (project) => {
      const history = await listPushEvaluationHistory(
        project.id,
        0,
        targetCount,
      );
      return {
        ...history,
        items: history.items.map(item => ({
          ...item,
          projectId: project.id,
          projectName: project.name,
        })),
      };
    }));

    results.forEach((result, index) => {
      if (result.status === 'fulfilled') loaded.push(result.value);
      else failedProjectIds.push(batch[index].id);
    });
  }

  if (loaded.length === 0) {
    throw new Error('Не удалось загрузить историю ни одного проекта.');
  }

  const totalItems = loaded.reduce(
    (sum, history) => sum + history.totalItems,
    0,
  );
  const items = loaded
    .flatMap(history => history.items)
    .sort((left, right) => {
      const byCreatedAt = Date.parse(right.createdAt) - Date.parse(left.createdAt);
      return byCreatedAt || right.runId.localeCompare(left.runId);
    })
    .slice(page * size, targetCount);

  return {
    projectId: 'all',
    page,
    size,
    totalItems,
    totalPages: Math.ceil(totalItems / size),
    items,
    failedProjectIds,
  };
};

export type PushSourceCsvDownload = {
  blob: Blob;
  filename: string;
};

export const downloadPushSourceCsv = async (
  runId: string,
): Promise<PushSourceCsvDownload> => {
  const response = await fetch(
    pushQualityOperationPath('downloadPushEvaluationSource', { runId }),
    { headers: { Accept: 'text/csv' } },
  );
  if (!response.ok) throw new Error(await errorMessage(response));
  return {
    blob: await response.blob(),
    filename: responseFilename(
      response.headers.get('Content-Disposition'),
      `push-quality-source-${runId}.csv`,
    ),
  };
};

export const uploadPushEvaluationCsv = async (
  projectId: string,
  file: File,
): Promise<PushEvaluationResponse> => {
  const form = new FormData();
  form.set('file', file);
  const response = await fetch(
    pushQualityOperationPath('uploadPushEvaluation', { projectId }),
    {
      method: 'POST',
      headers: { Accept: 'application/json' },
      body: form,
    },
  );
  if (!response.ok) throw new Error(await errorMessage(response));
  const body = await response.json() as PushEvaluationResponse;
  return { ...body, apiVersion: 'v1' };
};

export const startPushEvaluation = async (
  draft: PushEvaluationResponse,
  request: StartPushEvaluationRequest,
  idempotencyKey: string,
): Promise<PushEvaluationResponse> => {
  return startPushEvaluationV1(
    { ...draft, apiVersion: 'v1' },
    request,
    idempotencyKey,
  );
};

export const getPushEvaluationStatus = async (
  runId: string,
): Promise<PushEvaluationResponse> => {
  return getPushEvaluationStatusV1(runId);
};

export const getPushEvaluationDraftPreview = async (
  runId: string,
): Promise<PushPreflight> => {
  return getPushEvaluationDraftPreviewV1(runId);
};

export const getPushScoreExplanation = async (
  runId: string,
): Promise<PushScoreExplanation | PushScoreExplanationV1> => {
  return getPushScoreExplanationV1(runId);
};

export const getPushEvaluationRows = async (
  runId: string,
  filters: PushRowFilters,
  page: number,
  size: number,
  snapshotToken?: string,
  live = false,
): Promise<PushEvaluationRowsResponse> => {
  return getPushEvaluationRowsV1(
    runId, filters, page, size, snapshotToken, live,
  );
};

export const getPushEvaluatorResultsSummary = async (
  runId: string,
): Promise<PushEvaluatorResultSummary> => {
  const response = await api.get<PushEvaluatorResultSummary>(
    pushQualityOperationEndpoint('getPushEvaluatorResultsSummary', { runId }),
  );
  return response.data;
};

export const getPushEvaluatorRows = async (
  runId: string,
  evaluatorCode: string,
  page: number,
  size: number,
): Promise<PushEvaluatorRowsPage> => {
  const endpoint = pushQualityOperationEndpoint(
    'listPushEvaluatorResultRows',
    { runId, evaluatorCode },
  );
  const query = new URLSearchParams({
    page: String(page),
    size: String(size),
  });
  const response = await api.get<PushEvaluatorRowsPage>(
    `${endpoint}?${query}`,
  );
  return response.data;
};

export const getPushEvaluatorTriageMatrix = async (
  runId: string,
  page: number,
  size: number,
  evaluatorCodes: readonly string[] = [],
): Promise<PushEvaluatorTriageMatrixPage> => {
  const endpoint = pushQualityOperationEndpoint(
    'getPushEvaluatorTriageMatrix',
    { runId },
  );
  const query = new URLSearchParams({
    page: String(page),
    size: String(size),
  });
  evaluatorCodes.forEach((evaluatorCode) => {
    if (evaluatorCode.trim()) {
      query.append('evaluatorCodes', evaluatorCode.trim());
    }
  });
  const response = await api.get<PushEvaluatorTriageMatrixPage>(
    `${endpoint}?${query}`,
  );
  return response.data;
};

export type PushProblemAssociationFilters = {
  windowDays?: number;
  from?: string;
  to?: string;
  segmentId?: string;
  profileId?: string;
  source?: string;
  runTypes: readonly ('INITIAL' | 'FULL_RESCORE')[];
  rowVerdicts: readonly ('PASS' | 'REVIEW' | 'BLOCK')[];
  minimumSupportRows: number;
  minimumSupportRuns: number;
  includeLowSupport: boolean;
};

export const getPushProblemAssociations = async (
  projectId: string,
  filters: PushProblemAssociationFilters,
): Promise<PushProblemAssociationsResponse> => {
  const endpoint = pushQualityOperationEndpoint(
    'getPushProblemAssociations',
    { projectId },
  );
  const query = new URLSearchParams({
    minimumSupportRows: String(filters.minimumSupportRows),
    minimumSupportRuns: String(filters.minimumSupportRuns),
    includeLowSupport: String(filters.includeLowSupport),
    problemMode: 'LOW_SCORE_OR_FINDING',
  });
  if (filters.from && filters.to) {
    query.set('from', filters.from);
    query.set('to', filters.to);
  } else {
    query.set('windowDays', String(filters.windowDays ?? 90));
  }
  if (filters.segmentId) query.set('segmentId', filters.segmentId);
  if (filters.profileId) query.set('profileId', filters.profileId);
  if (filters.source) query.set('source', filters.source);
  filters.runTypes.forEach(value => query.append('runTypes', value));
  filters.rowVerdicts.forEach(value => query.append('rowVerdicts', value));
  const response = await api.get<PushProblemAssociationsResponse>(
    `${endpoint}?${query}`,
  );
  return response.data;
};

export const getPushProblemAssociationOccurrences = async (
  projectId: string,
  snapshotToken: string,
  leftEvaluatorCode: string,
  rightEvaluatorCode: string,
  page = 0,
  size = 25,
): Promise<PushProblemAssociationOccurrencesResponse> => {
  const endpoint = pushQualityOperationEndpoint(
    'listPushProblemAssociationOccurrences',
    { projectId, leftEvaluatorCode, rightEvaluatorCode },
  );
  const query = new URLSearchParams({
    snapshotToken,
    page: String(page),
    size: String(size),
    sort: 'LATEST_DESC',
  });
  const response = await api.get<PushProblemAssociationOccurrencesResponse>(
    `${endpoint}?${query}`,
  );
  return response.data;
};

export const getPushAllEvaluatorRows = async (
  runId: string,
  filters: PushAllEvaluatorRowsFilters,
  page: number,
  size: number,
  sort: PushAllEvaluatorRowsSortField,
  descending: boolean,
  sortOrders: readonly PushAllEvaluatorRowsSortOrder[] = [],
): Promise<PushAllEvaluatorRowsPage> => {
  const endpoint = pushQualityOperationEndpoint(
    'listAllPushEvaluatorResultRows',
    { runId },
  );
  const query = new URLSearchParams({
    page: String(page),
    size: String(size),
    sort,
    descending: String(descending),
  });
  if (sortOrders.length > 1) {
    sortOrders.forEach(order => query.append(
      'sortOrder',
      `${order.field}:${order.descending ? 'DESC' : 'ASC'}`,
    ));
  }
  Object.entries(filters).forEach(([name, value]) => {
    if (typeof value === 'string') {
      if (value.trim()) query.set(name, value.trim());
      return;
    }
    value?.forEach((item) => {
      if (item.trim()) query.append(name, item.trim());
    });
  });
  const response = await api.get<PushAllEvaluatorRowsPage>(
    `${endpoint}?${query}`,
  );
  return response.data;
};

export const getPushAllEvaluatorRowsFilterCount = async (
  runId: string,
  filters: PushAllEvaluatorRowsFilters,
): Promise<number> => {
  const page = await getPushAllEvaluatorRows(
    runId,
    filters,
    0,
    1,
    'ROW_NUMBER',
    false,
  );
  return page.totalItems;
};

export const getPushAnnotatedExportUrl = (
  runId: string,
  filters: PushRowFilters = {},
): string => {
  const query = new URLSearchParams({ format: 'annotated_csv' });
  Object.entries(filters).forEach(([name, value]) => {
    if (value?.trim()) query.set(name, value.trim());
  });
  return `/api/v1/push-evaluations/${encodeURIComponent(runId)}`
    + `/export?${query}`;
};

export const getPushEvaluatorResultsExportUrl = (
  runId: string,
  filters: PushRowFilters = {},
): string => {
  const query = new URLSearchParams({ format: 'evaluator_results_csv' });
  Object.entries(filters).forEach(([name, value]) => {
    if (value?.trim()) query.set(name, value.trim());
  });
  return `/api/v1/push-evaluations/${encodeURIComponent(runId)}`
    + `/export?${query}`;
};

export const getPushDashboardJsonUrl = (
  runId: string,
  filters: PushRowFilters = {},
): string => {
  const query = new URLSearchParams();
  Object.entries(filters).forEach(([name, value]) => {
    if (value?.trim()) query.set(name, value.trim());
  });
  const suffix = query.size > 0 ? `?${query}` : '';
  return `/api/v1/push-evaluations/${encodeURIComponent(runId)}`
    + `/dashboard${suffix}`;
};

const getPushDocumentExportUrl = (
  runId: string,
  document: 'summary',
  filters: PushRowFilters = {},
): string => {
  const query = new URLSearchParams();
  Object.entries(filters).forEach(([name, value]) => {
    if (value?.trim()) query.set(name, value.trim());
  });
  const suffix = query.size > 0 ? `?${query}` : '';
  return `/api/v1/push-evaluations/${encodeURIComponent(runId)}`
    + `/export/${document}${suffix}`;
};

export const getPushHumanSummaryUrl = (
  runId: string,
  filters: PushRowFilters = {},
): string => getPushDocumentExportUrl(runId, 'summary', filters);

export const getPushDashboard = async (
  runId: string,
  filters: PushRowFilters = {},
  snapshotAnchorToken?: string,
): Promise<PushDashboardResponse> => {
  const query = new URLSearchParams();
  Object.entries(filters).forEach(([name, value]) => {
    if (value?.trim()) query.set(name, value.trim());
  });
  return getPushDashboardV1(runId, query, snapshotAnchorToken);
};

export const getPushMetricTrends = async (
  projectId: string,
  metricKey: string,
  from: string,
  to: string,
  runId?: string,
): Promise<PushTrendResponse> => {
  const query = new URLSearchParams({
    metricKey,
    from,
    to,
  });
  void runId;
  return getPushMetricTrendsV1(projectId, query);
};

export const getPushOperationalDashboard = async (
  projectId: string,
  from: string,
  to: string,
): Promise<PushOperationalDashboardResponse> => {
  const query = new URLSearchParams({ from, to });
  const response = await api.get<PushOperationalDashboardResponse>(
    `/projects/${encodeURIComponent(projectId)}`
      + `/push-quality/operations?${query}`,
  );
  return response.data;
};

export type PushAnnotatedExportDownload = {
  blob: Blob;
  filename: string;
};

export const downloadPushAnnotatedExport = async (
  runId: string,
  filters: PushRowFilters,
  snapshotToken?: string,
): Promise<PushAnnotatedExportDownload> => {
  const headers: Record<string, string> = { Accept: 'text/csv' };
  if (snapshotToken) headers['X-Push-Snapshot-Token'] = snapshotToken;
  const options = { headers };
  const response = await fetch(getPushAnnotatedExportUrl(runId, filters), options);
  if (!response.ok) throw new Error(await errorMessage(response));
  return {
    blob: await response.blob(),
    filename: responseFilename(
      response.headers.get('Content-Disposition'),
      `annotated-${runId}.csv`,
    ),
  };
};

export const downloadPushEvaluatorResultsExport = async (
  runId: string,
  filters: PushRowFilters,
  snapshotToken?: string,
): Promise<PushAnnotatedExportDownload> => {
  const headers: Record<string, string> = { Accept: 'text/csv' };
  if (snapshotToken) headers['X-Push-Snapshot-Token'] = snapshotToken;
  const response = await fetch(
    getPushEvaluatorResultsExportUrl(runId, filters),
    { headers },
  );
  if (!response.ok) throw new Error(await errorMessage(response));
  return {
    blob: await response.blob(),
    filename: responseFilename(
      response.headers.get('Content-Disposition'),
      `evaluator-results-${runId}.csv`,
    ),
  };
};

export const downloadPushDocumentExport = async (
  url: string,
  snapshotToken: string | undefined,
  accept: 'application/json' | 'text/plain',
  fallbackFilename = 'push-quality-export',
): Promise<PushAnnotatedExportDownload> => {
  const headers: Record<string, string> = { Accept: accept };
  if (snapshotToken) headers['X-Push-Snapshot-Token'] = snapshotToken;
  const options = { headers };
  const response = await fetch(url, options);
  if (!response.ok) throw new Error(await errorMessage(response));
  return {
    blob: await response.blob(),
    filename: responseFilename(
      response.headers.get('Content-Disposition'),
      fallbackFilename,
    ),
  };
};

export const comparePushEvaluationRuns = async (
  projectId: string,
  baselineRunId: string,
  candidateRunId: string,
): Promise<PushCompareResponse> => {
  return comparePushEvaluationRunsV1(
    projectId, baselineRunId, candidateRunId,
  );
};

export const getPushRowDetail = async (
  runId: string,
  rowId: string,
  rowEvaluationId?: string,
): Promise<PushRowDetail> => {
  return getPushRowDetailV1(runId, rowId, rowEvaluationId);
};

export const getPushSemanticExchange = async (
  runId: string,
  rowId: string,
  rowEvaluationId: string,
  stageAttemptId: string,
): Promise<PushSemanticExchange | PushSemanticExchangeV1> => {
  return getPushSemanticExchangeV1(
    runId, rowId, rowEvaluationId, stageAttemptId,
  );
};

export const createPushRowEvaluation = async (
  detail: PushRowDetail,
  request: PushRowEvaluationRequest,
  idempotencyKey: string,
): Promise<PushRowEvaluationCreated> => {
  return createPushRowEvaluationV1(detail, request, idempotencyKey);
};

export const retryPushRowEvaluation = async (
  detail: PushRowDetail,
  idempotencyKey: string,
): Promise<PushRowEvaluationCreated> => {
  return retryPushRowEvaluationV1(detail, idempotencyKey);
};

export const cancelPushRowEvaluation = async (
  detail: PushRowDetail,
  idempotencyKey: string,
): Promise<PushRowEvaluationCreated> => {
  return cancelPushRowEvaluationV1(detail, idempotencyKey);
};

export const createCorrectedPushRun = async (
  detail: PushRowDetail,
  parentDecisionVersion: number,
  reason: string,
  idempotencyKey: string,
): Promise<PushCorrectedRunCreated> => {
  return createCorrectedPushRunV1(
    detail, parentDecisionVersion, reason, idempotencyKey,
  );
};

export const reviewPushRow = async (
  detail: PushRowDetail,
  action: PushReviewAction,
  reason: string,
  findingId: string | null,
): Promise<PushReviewResult> => {
  return reviewPushRowV1(detail, action, reason, findingId);
};

export const createCorrectedPushExport = async (
  detail: PushRowDetail,
  idempotencyKey: string,
): Promise<PushCorrectedExportCreated> => {
  return createCorrectedPushExportV1(detail, idempotencyKey);
};

export const getPushExportStatus = async (
  runId: string,
  exportId: string,
): Promise<PushExportStatus> => {
  return getPushExportStatusV1(runId, exportId);
};

const responseFilename = (
  contentDisposition: string | null,
  fallback: string,
): string => {
  const encoded = contentDisposition?.match(/filename\*=UTF-8''([^;]+)/i);
  const plain = contentDisposition?.match(/filename="?([^";]+)"?/i);
  const raw = encoded?.[1] ? decodeURIComponent(encoded[1]) : plain?.[1];
  const safe = raw?.replace(/[\\/:*?"<>|]/g, '_').trim();
  return safe || fallback;
};

export const downloadPushExport = async (
  runId: string,
  exportId: string,
  downloadToken: string,
): Promise<PushExportDownload> => {
  const response = await fetch(
    `/api/v1/push-evaluations/${encodeURIComponent(runId)}`
      + `/exports/${encodeURIComponent(exportId)}/download`,
    {
      headers: {
        Accept: 'text/csv',
        'X-Export-Token': downloadToken,
      },
    },
  );
  if (!response.ok) throw new Error(await errorMessage(response));
  return {
    blob: await response.blob(),
    filename: responseFilename(
      response.headers.get('Content-Disposition'),
      `push-corrected-${exportId}.csv`,
    ),
  };
};

export const cancelPushEvaluation = async (
  runId: string,
): Promise<PushEvaluationResponse> => {
  return cancelPushEvaluationV1(runId);
};

export const pausePushEvaluation = async (
  runId: string,
): Promise<PushEvaluationResponse> => {
  return pausePushEvaluationV1(runId);
};

export const resumePushEvaluation = async (
  runId: string,
): Promise<PushEvaluationResponse> => {
  return resumePushEvaluationV1(runId);
};

export const deletePushEvaluation = async (
  runId: string,
): Promise<void> => {
  return deletePushEvaluationV1(runId);
};

export const retryPushEvaluation = async (
  runId: string,
  idempotencyKey: string,
): Promise<PushRunCommandResponse> => {
  return retryPushEvaluationV1(runId, idempotencyKey);
};

export const rescorePushEvaluation = async (
  runId: string,
  idempotencyKey: string,
): Promise<PushEvaluationResponse> => {
  return rescorePushEvaluationV1(runId, idempotencyKey);
};
