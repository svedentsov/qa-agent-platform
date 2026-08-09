import { api } from '../../api';
import {
  PUSH_QUALITY_PAGE_LIMITS,
  pushQualityOperationEndpoint,
  pushQualityOperationPath,
} from './pushQualityApiContract.generated';
import {
  cancelPushEvaluationV1,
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
  rescorePushEvaluationV1,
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
  PushProfileBuilderCatalog,
  PushProfileDraft as PushProfileDraftResource,
  PushProfileFamilySummary,
  PushProfileForm,
  PushProfilePresetCode,
  PushProfileVersion,
  PushProfileVersionDetail,
  PushScoreExplanation,
  PushSemanticExchange,
} from './pushQualityApiContract.generated';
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

export type PushProfileDraftEnvelope = {
  draft: PushProfileDraftResource;
  etag: string;
};

const profileDraftEnvelope = (
  data: PushProfileDraftResource,
): PushProfileDraftEnvelope => ({
  draft: data,
  etag: `"push-profile-draft-${data.revision}"`,
});

export const getPushProfileBuilderCatalog = async (
  projectId: string,
): Promise<PushProfileBuilderCatalog> => {
  const response = await api.get<PushProfileBuilderCatalog>(
    pushQualityOperationEndpoint(
      'getPushEvaluationProfileBuilderCatalog',
      { projectId },
    ),
  );
  return response.data;
};

export const listPushProfileFamilies = async (
  projectId: string,
  limit = PUSH_QUALITY_PAGE_LIMITS.profileFamilies.serverDefault,
  offset = 0,
): Promise<PushProfileFamilySummary[]> => {
  const response = await api.get<PushProfileFamilySummary[]>(
    pushQualityOperationEndpoint(
      'listPushEvaluationProfileFamilies',
      { projectId },
    ),
    { params: { limit, offset } },
  );
  return response.data;
};

export const createPushProfileDraft = async (
  projectId: string,
  presetCode: PushProfilePresetCode,
  idempotencyKey: string,
  baseProfileId?: string,
): Promise<PushProfileDraftEnvelope> => {
  const response = await api.post<PushProfileDraftResource>(
    pushQualityOperationEndpoint(
      'createPushEvaluationProfileDraft',
      { projectId },
    ),
    baseProfileId ? { presetCode, baseProfileId } : { presetCode },
    { headers: { 'Idempotency-Key': idempotencyKey } },
  );
  return profileDraftEnvelope(response.data);
};

export const abandonPushProfileDraft = async (
  projectId: string,
  draftId: string,
  etag: string,
  idempotencyKey: string,
): Promise<PushProfileDraftEnvelope> => {
  const response = await api.post<PushProfileDraftResource>(
    pushQualityOperationEndpoint(
      'abandonPushEvaluationProfileDraft',
      { projectId, draftId },
    ),
    undefined,
    {
      headers: {
        'If-Match': etag,
        'Idempotency-Key': idempotencyKey,
      },
    },
  );
  return profileDraftEnvelope(response.data);
};

export const getPushProfileDraft = async (
  projectId: string,
  draftId: string,
): Promise<PushProfileDraftEnvelope> => {
  const response = await api.get<PushProfileDraftResource>(
    pushQualityOperationEndpoint(
      'getPushEvaluationProfileDraft',
      { projectId, draftId },
    ),
  );
  return profileDraftEnvelope(response.data);
};

export const updatePushProfileDraft = async (
  projectId: string,
  draftId: string,
  etag: string,
  form: PushProfileForm,
): Promise<PushProfileDraftEnvelope> => {
  const response = await api.patch<PushProfileDraftResource>(
    pushQualityOperationEndpoint(
      'updatePushEvaluationProfileDraft',
      { projectId, draftId },
    ),
    { form },
    { headers: { 'If-Match': etag } },
  );
  return profileDraftEnvelope(response.data);
};

export const validatePushProfileDraft = async (
  projectId: string,
  draftId: string,
  etag: string,
  idempotencyKey: string,
): Promise<PushProfileDraftEnvelope> => {
  const response = await api.post<PushProfileDraftResource>(
    pushQualityOperationEndpoint(
      'validatePushEvaluationProfileDraft',
      { projectId, draftId },
    ),
    undefined,
    {
      headers: {
        'If-Match': etag,
        'Idempotency-Key': idempotencyKey,
      },
    },
  );
  return profileDraftEnvelope(response.data);
};

export const listPushProfileVersions = async (
  projectId: string,
  familyId: string,
  limit = PUSH_QUALITY_PAGE_LIMITS.profileVersions.serverDefault,
  offset = 0,
): Promise<PushProfileVersion[]> => {
  const response = await api.get<PushProfileVersion[]>(
    pushQualityOperationEndpoint(
      'listPushEvaluationProfileVersions',
      { projectId, familyId },
    ),
    { params: { limit, offset } },
  );
  return response.data;
};

export const getPushProfileVersion = async (
  projectId: string,
  familyId: string,
  version: number,
): Promise<PushProfileVersionDetail> => {
  const response = await api.get<PushProfileVersionDetail>(
    pushQualityOperationEndpoint(
      'getPushEvaluationProfileVersion',
      { projectId, familyId, version },
    ),
  );
  return response.data;
};

export const publishPushProfileDraft = async (
  projectId: string,
  draftId: string,
  etag: string,
  idempotencyKey: string,
): Promise<PushProfileVersion> => {
  const response = await api.post<PushProfileVersion>(
    pushQualityOperationEndpoint(
      'publishPushEvaluationProfileDraft',
      { projectId, draftId },
    ),
    undefined,
    {
      headers: {
        'If-Match': etag,
        'Idempotency-Key': idempotencyKey,
      },
    },
  );
  return response.data;
};

export const makeDefaultPushProfileVersion = async (
  projectId: string,
  familyId: string,
  version: number,
  idempotencyKey: string,
): Promise<PushProfileVersion> => {
  const response = await api.post<PushProfileVersion>(
    pushQualityOperationEndpoint(
      'makeDefaultPushEvaluationProfileVersion',
      { projectId, familyId, version },
    ),
    undefined,
    { headers: { 'Idempotency-Key': idempotencyKey } },
  );
  return response.data;
};

export const retirePushProfileVersion = async (
  projectId: string,
  familyId: string,
  version: number,
  reasonCode: string,
  idempotencyKey: string,
): Promise<PushProfileVersion> => {
  const response = await api.post<PushProfileVersion>(
    pushQualityOperationEndpoint(
      'retirePushEvaluationProfileVersion',
      { projectId, familyId, version },
    ),
    { reasonCode },
    { headers: { 'Idempotency-Key': idempotencyKey } },
  );
  return response.data;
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
    .map(item => ({ ...item, apiVersion: 'v1' as const }))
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
  document: 'structured-remediations' | 'summary',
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

export const getPushStructuredExportUrl = (
  runId: string,
  filters: PushRowFilters = {},
): string => getPushDocumentExportUrl(
  runId,
  'structured-remediations',
  filters,
);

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
  snapshotToken: string,
): Promise<PushAnnotatedExportDownload> => {
  const options = {
    headers: {
      Accept: 'text/csv',
      'X-Push-Snapshot-Token': snapshotToken,
    },
  };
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

export const downloadPushDocumentExport = async (
  url: string,
  snapshotToken: string,
  accept: 'application/json' | 'text/plain',
): Promise<PushAnnotatedExportDownload> => {
  const options = {
    headers: {
      Accept: accept,
      'X-Push-Snapshot-Token': snapshotToken,
    },
  };
  const response = await fetch(url, options);
  if (!response.ok) throw new Error(await errorMessage(response));
  return {
    blob: await response.blob(),
    filename: responseFilename(
      response.headers.get('Content-Disposition'),
      'push-quality-export',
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
