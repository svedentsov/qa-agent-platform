export type PushDatasetPurpose = 'REGRESSION' | 'CALIBRATION' | 'HELD_OUT';
export type PushDatasetVerdict = 'PASS' | 'WARN' | 'REVIEW' | 'BLOCK';
export type PushDatasetDecision = PushDatasetVerdict | 'ABSTAIN';
export type PushDatasetLabelStatus = 'UNLABELED' | 'LABELED' | 'REVIEWED' | 'ADJUDICATED';

export type PushDatasetEvaluatorExpectation = {
  code: string;
  decision: PushDatasetDecision;
  minimumScore: number | null;
  maximumScore: number | null;
  findingCodes: string[];
};

export type PushDatasetItem = {
  id: string;
  datasetId: string;
  title: string;
  description: string;
  locale: string;
  platform: 'ANDROID' | 'IOS';
  campaignType: 'PROMO' | 'REACTIVATION' | 'SERVICE';
  userId: string | null;
  insightTitle: string | null;
  insightDescription: string | null;
  subjectGroupKey: string | null;
  expectedVerdict: PushDatasetVerdict;
  oracleVisible: boolean;
  evaluatorExpectations: PushDatasetEvaluatorExpectation[];
  labelStatus: PushDatasetLabelStatus;
  tags: string[];
  revision: number;
  updatedAt: string;
};

export type PushDatasetSummary = {
  id: string;
  projectId: string;
  name: string;
  description: string;
  purpose: PushDatasetPurpose;
  status: 'ACTIVE' | 'ARCHIVED';
  revision: number;
  readyRevision: number | null;
  itemCount: number;
  labeledItemCount: number;
  createdAt: string;
  updatedAt: string;
};

export type PushDataset = PushDatasetSummary & {
  items: PushDatasetItem[];
};

export type PushDatasetRevision = {
  id: string;
  projectId: string;
  datasetId: string;
  revisionNumber: number;
  datasetRevision: number;
  purpose: PushDatasetPurpose;
  itemCount: number;
  contentSha256: string;
  createdBy: string;
  createdAt: string;
};

export type PushDatasetEvaluatorVersionSelection = {
  evaluatorCode: string;
  evaluatorVersionId: string;
};

export type PushDatasetQualityMetrics = {
  evaluated: number;
  truePositive: number;
  falsePositive: number;
  trueNegative: number;
  falseNegative: number;
  abstained: number;
  exactDecisionMatches: number;
  exactDecisionAccuracy: number;
  accuracy: number;
  precision: number;
  recall: number;
  f1: number;
  scoreMeanAbsoluteError: number | null;
  findingCodePrecision: number;
  findingCodeRecall: number;
};

export type PushDatasetTestRun = {
  id: string;
  projectId: string;
  datasetId: string;
  datasetRevisionId: string;
  suiteId?: string;
  parentRunId?: string;
  operationalRunId?: string;
  profilePublicationId: string;
  profileId: string;
  profileVersion: number;
  executionPlanDigest: string;
  purpose: PushDatasetPurpose;
  status: 'PREPARING' | 'RUNNING' | 'COMPLETED' | 'PARTIAL' | 'FAILED';
  revision: number;
  attempt: number;
  itemCount: number;
  completedItemCount: number;
  failedItemCount: number;
  metrics?: {
    completedItems: number;
    failedItems: number;
    evaluators: Record<string, PushDatasetQualityMetrics>;
  };
  failureCode?: string;
  createdAt: string;
  startedAt?: string;
  updatedAt: string;
  completedAt?: string;
};

const ACTIVE_TEST_RUN_STATUSES = new Set<PushDatasetTestRun['status']>([
  'PREPARING',
  'RUNNING',
]);

export const pushDatasetRunPollInterval = (
  runs: readonly PushDatasetTestRun[] | undefined,
): 2_000 | false => (
  runs?.some(run => ACTIVE_TEST_RUN_STATUSES.has(run.status)) ? 2_000 : false
);

export type PushDatasetTestRunItem = {
  itemId: string;
  ordinal: number;
  name: string;
  input: {
    title: string;
    body: string;
    locale: string;
    platform: string;
    campaignType: string;
    id: string | null;
    insightTitle: string | null;
    insightDescription: string | null;
    subjectGroupKey: string | null;
  };
  status: 'QUEUED' | 'RUNNING' | 'COMPLETED' | 'FAILED';
  predictions: Record<string, {
    itemId: string;
    decision: string;
    score: number | null;
    findingCodes: string[];
  }>;
  quality: Record<string, PushDatasetQualityMetrics>;
  errorCode?: string;
  detailsRedacted: boolean;
  startedAt?: string;
  completedAt?: string;
};

export type CreatePushDatasetInput = Pick<PushDataset, 'name' | 'description' | 'purpose'>;
export type UpdatePushDatasetInput = Pick<PushDataset, 'name' | 'description'>;
export type CreatePushDatasetItemInput = Pick<
  PushDatasetItem,
  | 'title'
  | 'description'
  | 'locale'
  | 'platform'
  | 'campaignType'
  | 'userId'
  | 'insightTitle'
  | 'insightDescription'
  | 'subjectGroupKey'
  | 'expectedVerdict'
>;

type DatasetResponse = Omit<
  PushDatasetSummary,
  'labeledItemCount' | 'readyRevision'
> & {
  labeledItemCount?: number;
};
type ItemResponse = {
  id: string;
  datasetId: string;
  input: {
    title: string;
    body: string;
    locale: string;
    platform: PushDatasetItem['platform'];
    campaignType: PushDatasetItem['campaignType'];
    id?: string | null;
    insightTitle?: string | null;
    insightDescription?: string | null;
    subjectGroupKey?: string | null;
  };
  oracle: null | {
    overallVerdict: PushDatasetVerdict;
    evaluatorExpectations: Record<string, {
      decision: PushDatasetDecision;
      minimumScore: number | null;
      maximumScore: number | null;
      findingCodes: string[];
    }>;
  };
  oracleVisible: boolean;
  labelStatus: PushDatasetLabelStatus;
  revision: number;
  updatedAt: string;
};

const endpoint = (projectId: string, suffix = ''): string => (
  `/api/v1/projects/${encodeURIComponent(projectId)}/push-quality/datasets${suffix}`
);

const qualityEndpoint = (projectId: string, suffix: string): string => (
  `/api/v1/projects/${encodeURIComponent(projectId)}/push-quality${suffix}`
);

class PushDatasetApiError extends Error {
  constructor(readonly status: number, message: string) {
    super(message);
    this.name = 'PushDatasetApiError';
  }
}

const request = async <T,>(url: string, init?: RequestInit): Promise<T> => {
  const response = await fetch(url, {
    credentials: 'same-origin',
    ...init,
    headers: {
      Accept: 'application/json',
      ...(init?.body ? { 'Content-Type': 'application/json' } : {}),
      ...init?.headers,
    },
  });
  if (!response.ok) {
    let detail = `Ошибка API (${response.status})`;
    try {
      const payload = await response.json() as { detail?: string; message?: string };
      detail = payload.detail ?? payload.message ?? detail;
    } catch {
      // Keep the stable status fallback when the proxy returned no JSON body.
    }
    throw new PushDatasetApiError(response.status, detail);
  }
  if (response.status === 204) return undefined as T;
  return response.json() as Promise<T>;
};

const mapItem = (item: ItemResponse): PushDatasetItem => ({
  id: item.id,
  datasetId: item.datasetId,
  title: item.input.title,
  description: item.input.body,
  locale: item.input.locale,
  platform: item.input.platform,
  campaignType: item.input.campaignType,
  userId: item.input.id ?? null,
  insightTitle: item.input.insightTitle ?? null,
  insightDescription: item.input.insightDescription ?? null,
  subjectGroupKey: item.input.subjectGroupKey ?? null,
  expectedVerdict: item.oracle?.overallVerdict ?? 'PASS',
  oracleVisible: item.oracleVisible,
  evaluatorExpectations: Object.entries(item.oracle?.evaluatorExpectations ?? {})
    .map(([code, expectation]) => ({
      code,
      decision: expectation.decision,
      minimumScore: expectation.minimumScore,
      maximumScore: expectation.maximumScore,
      findingCodes: expectation.findingCodes ?? [],
    }))
    .sort((left, right) => left.code.localeCompare(right.code)),
  labelStatus: item.labelStatus,
  tags: [],
  revision: item.revision,
  updatedAt: item.updatedAt,
});

const loadItems = async (projectId: string, datasetId: string): Promise<PushDatasetItem[]> => {
  const items = await request<ItemResponse[]>(endpoint(
    projectId,
    `/${encodeURIComponent(datasetId)}/items`,
  ));
  return items.map(mapItem);
};

const countLabeledItems = (items: readonly PushDatasetItem[]): number => (
  items.filter(item => item.labelStatus !== 'UNLABELED').length
);

const mapDatasetSummary = (
  dataset: DatasetResponse,
  legacyLabeledItemCount = 0,
): PushDatasetSummary => ({
  ...dataset,
  labeledItemCount: dataset.labeledItemCount ?? legacyLabeledItemCount,
  readyRevision: null,
});

const mapDataset = async (
  projectId: string,
  dataset: DatasetResponse,
): Promise<PushDataset> => {
  const items = await loadItems(projectId, dataset.id);
  return {
    ...mapDatasetSummary(dataset, countLabeledItems(items)),
    items,
  };
};

export const listPushDatasetsMvp = async (
  projectId: string,
): Promise<PushDatasetSummary[]> => {
  const datasets = await request<DatasetResponse[]>(endpoint(projectId));
  return Promise.all(datasets.map(async (dataset) => {
    if (dataset.labeledItemCount != null) return mapDatasetSummary(dataset);
    const items = await loadItems(projectId, dataset.id);
    return mapDatasetSummary(dataset, countLabeledItems(items));
  }));
};

export const getPushDatasetMvp = async (
  projectId: string,
  datasetId: string,
): Promise<PushDataset | null> => {
  try {
    const dataset = await request<DatasetResponse>(endpoint(projectId, `/${encodeURIComponent(datasetId)}`));
    return mapDataset(projectId, dataset);
  } catch (error) {
    if (error instanceof PushDatasetApiError && error.status === 404) return null;
    throw error;
  }
};

export const getPushDatasetItemMvp = async (
  projectId: string,
  datasetId: string,
  itemId: string,
): Promise<PushDatasetItem | null> => {
  try {
    const item = await request<ItemResponse>(endpoint(
      projectId,
      `/${encodeURIComponent(datasetId)}/items/${encodeURIComponent(itemId)}`,
    ));
    return mapItem(item);
  } catch (error) {
    if (error instanceof PushDatasetApiError && error.status === 404) return null;
    throw error;
  }
};

export const createPushDatasetMvp = async (
  projectId: string,
  input: CreatePushDatasetInput,
): Promise<PushDataset> => {
  const dataset = await request<DatasetResponse>(endpoint(projectId), {
    method: 'POST',
    body: JSON.stringify(input),
  });
  return { ...mapDatasetSummary(dataset), items: [] };
};

export const updatePushDatasetMvp = async (
  projectId: string,
  datasetId: string,
  revision: number,
  input: UpdatePushDatasetInput,
): Promise<PushDatasetSummary> => {
  const dataset = await request<DatasetResponse>(endpoint(
    projectId,
    `/${encodeURIComponent(datasetId)}`,
  ), {
    method: 'PATCH',
    headers: { 'If-Match': `"push-dataset-${revision}"` },
    body: JSON.stringify(input),
  });
  return mapDatasetSummary(dataset);
};

export const deletePushDatasetMvp = (
  projectId: string,
  datasetId: string,
  revision: number,
): Promise<void> => request<void>(endpoint(
  projectId,
  `/${encodeURIComponent(datasetId)}`,
), {
  method: 'DELETE',
  headers: { 'If-Match': `"push-dataset-${revision}"` },
});

export const createPushDatasetItemMvp = async (
  projectId: string,
  datasetId: string,
  input: CreatePushDatasetItemInput,
): Promise<PushDatasetItem> => {
  const item = await request<ItemResponse>(endpoint(
    projectId,
    `/${encodeURIComponent(datasetId)}/items`,
  ), {
    method: 'POST',
    body: JSON.stringify({
      name: input.title,
      input: {
        title: input.title,
        body: input.description,
        locale: input.locale,
        platform: input.platform,
        campaignType: input.campaignType,
        id: input.userId,
        insightTitle: input.insightTitle,
        insightDescription: input.insightDescription,
        subjectGroupKey: input.subjectGroupKey,
      },
      oracle: {
        overallVerdict: input.expectedVerdict,
        evaluatorExpectations: {},
      },
      labelStatus: 'LABELED',
    }),
  });
  return mapItem(item);
};

export const listPushDatasetRevisions = (
  projectId: string,
  datasetId: string,
): Promise<PushDatasetRevision[]> => request(qualityEndpoint(
  projectId,
  `/datasets/${encodeURIComponent(datasetId)}/revisions`,
));

export const createPushDatasetRevision = (
  projectId: string,
  datasetId: string,
  datasetRevision: number,
): Promise<PushDatasetRevision> => request(qualityEndpoint(
  projectId,
  `/datasets/${encodeURIComponent(datasetId)}/revisions`,
), {
  method: 'POST',
  headers: { 'If-Match': `"push-dataset-${datasetRevision}"` },
});

export const listPushDatasetTestRuns = (
  projectId: string,
  datasetId: string,
): Promise<PushDatasetTestRun[]> => request(qualityEndpoint(
  projectId,
  `/datasets/${encodeURIComponent(datasetId)}/test-runs`,
));

export const listPushDatasetTestRunItems = (
  projectId: string,
  runId: string,
): Promise<PushDatasetTestRunItem[]> => request(qualityEndpoint(
  projectId,
  `/dataset-test-runs/${encodeURIComponent(runId)}/items`,
));

const idempotencyKey = (operation: string): string => {
  const suffix = globalThis.crypto?.randomUUID?.()
    ?? `${Date.now()}-${Math.random().toString(16).slice(2)}`;
  return `push-dataset-${operation}-${suffix}`;
};

export const launchPushDatasetTestRun = (
  projectId: string,
  datasetId: string,
  input: {
    datasetRevisionId: string;
    profilePublicationId: string;
    evaluatorVersions?: PushDatasetEvaluatorVersionSelection[];
  },
): Promise<PushDatasetTestRun> => request(qualityEndpoint(
  projectId,
  `/datasets/${encodeURIComponent(datasetId)}/test-runs`,
), {
  method: 'POST',
  headers: { 'Idempotency-Key': idempotencyKey('run') },
  body: JSON.stringify({ ...input, evaluatorVersions: input.evaluatorVersions ?? [] }),
});

export const retryPushDatasetTestRun = (
  projectId: string,
  runId: string,
): Promise<PushDatasetTestRun> => request(qualityEndpoint(
  projectId,
  `/dataset-test-runs/${encodeURIComponent(runId)}/retry`,
), {
  method: 'POST',
  headers: { 'Idempotency-Key': idempotencyKey('retry') },
});

// Compatibility seam for older tests; the implementation no longer uses localStorage.
export const resetPushDatasetMvpStoreForTests = (): void => undefined;
