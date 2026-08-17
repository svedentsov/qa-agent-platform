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
  expectedVerdict: PushDatasetVerdict;
  oracleVisible: boolean;
  evaluatorExpectations: PushDatasetEvaluatorExpectation[];
  labelStatus: PushDatasetLabelStatus;
  tags: string[];
  revision: number;
  updatedAt: string;
};

export type PushDataset = {
  id: string;
  projectId: string;
  name: string;
  description: string;
  purpose: PushDatasetPurpose;
  status: 'ACTIVE' | 'ARCHIVED';
  revision: number;
  readyRevision: number | null;
  updatedAt: string;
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
export type CreatePushDatasetItemInput = Pick<
  PushDatasetItem,
  'title' | 'description' | 'locale' | 'platform' | 'campaignType' | 'expectedVerdict'
>;

type DatasetResponse = Omit<PushDataset, 'items' | 'readyRevision'> & { itemCount: number };
type ItemResponse = {
  id: string;
  datasetId: string;
  input: {
    title: string;
    body: string;
    locale: string;
    platform: PushDatasetItem['platform'];
    campaignType: PushDatasetItem['campaignType'];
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

const mapDataset = async (
  projectId: string,
  dataset: DatasetResponse,
): Promise<PushDataset> => ({
  ...dataset,
  readyRevision: null,
  items: await loadItems(projectId, dataset.id),
});

export const listPushDatasetsMvp = async (projectId: string): Promise<PushDataset[]> => {
  const datasets = await request<DatasetResponse[]>(endpoint(projectId));
  return Promise.all(datasets.map(dataset => mapDataset(projectId, dataset)));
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
  return mapDataset(projectId, dataset);
};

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
