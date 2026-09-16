import type { PushSemanticExchangeV1 } from './pushQualityAuditApiContract.generated';
import type { PushQualityGoldenDatasetProgressV1 } from './pushEvaluatorQualityApiContract.generated';
import type {
  PushDatasetCatalog as PushDatasetCatalogResponse,
  PushDatasetCatalogEntry,
  PushDatasetCatalogPurpose as PushDatasetCatalogPurposeContract,
  PushDatasetCatalogSubject,
  PushDatasetCommand,
  PushDatasetCreateRequest,
  PushDatasetDetail as PushDatasetDetailResponse,
  PushDatasetItem as PushDatasetItemResponse,
  PushDatasetItemPatchRequest,
  PushDatasetItemCommand,
  PushDatasetItemCreateRequest,
  PushDatasetItemReviewCommand,
  PushDatasetItemPage as PushDatasetItemPageResponse,
  PushDatasetLifecycle as PushDatasetLifecycleContract,
  PushDatasetPurpose as PushDatasetPurposeContract,
  PushDatasetRevisionHistory as PushDatasetRevisionHistoryResponse,
  PushDatasetReviewRequest,
  PushDatasetAdjudicateRequest,
  PushDatasetReviewState as PushDatasetReviewStateContract,
  PushDatasetAdjudicationState as PushDatasetAdjudicationStateContract,
} from './pushQualityApiContract.generated';
import type { PushDatasetSubjectSchema } from './pushDatasetSubjectAdapterRegistry';

export type PushDatasetPurpose = PushDatasetPurposeContract;
export type PushDatasetCatalogPurpose = PushDatasetCatalogPurposeContract;
export type PushDatasetStatus = PushDatasetLifecycleContract;
export type PushDatasetReviewState = PushDatasetReviewStateContract;
export type PushDatasetAdjudicationState = PushDatasetAdjudicationStateContract;
export type PushDatasetReviewDecision = PushDatasetReviewRequest['decision'];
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
  insightTitle: string | null;
  insightDescription: string | null;
  expectedVerdict: PushDatasetDecision | null;
  oracleVisible: boolean;
  evaluatorExpectations: PushDatasetEvaluatorExpectation[];
  labelStatus: PushDatasetLabelStatus;
  reviewState?: PushDatasetReviewState;
  adjudicationState?: PushDatasetAdjudicationState;
  tags: string[];
  revision: number;
  updatedAt: string;
};

export type PushDatasetSummary = {
  id: string;
  projectId: string;
  name: string;
  description: string;
  purpose: PushDatasetCatalogPurpose;
  status: PushDatasetStatus;
  revision: number;
  readyRevision: number | null;
  itemCount: number;
  labeledItemCount: number;
  createdAt: string | null;
  updatedAt: string;
  subject: PushDatasetSubjectSchema;
  targetEvaluatorCode?: string | null;
  anchorEvaluatorVersionId?: string | null;
  golden?: PushDatasetGoldenMetadata | null;
};

/** Golden aggregate metadata from the canonical dataset catalog only. */
export type PushDatasetGoldenMetadata = {
  programId: string;
  evaluatorCode: string;
  anchorEvaluatorVersionId: string;
  anchorEvaluatorVersionNumber: number;
  lifecycleStage: string;
  sourceCutoffAt: string | null;
  sourceItemCount: number;
  labeledItemCount: number;
  readinessReady: boolean;
  materialized: boolean;
  published: boolean;
};

export type PushDatasetCatalog = {
  projectId: string;
  datasets: PushDatasetSummary[];
  goldenProgramProgress: PushQualityGoldenDatasetProgressV1 | null;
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
  purpose: Exclude<PushDatasetPurpose, 'SCREENING'>;
  itemCount: number;
  contentSha256: string;
  sourceReadyManifestId: string | null;
  sourceReadyManifestSha256: string | null;
  contaminationStatus: 'UNKNOWN' | 'CLEAN' | 'CONTAMINATED';
  contaminationReasonCode?: string | null;
  createdBy: string;
  createdAt: string;
};

export type PushDatasetIndependentControlIsolationReceipt = {
  id: string;
  projectId: string;
  datasetId: string;
  revisionId: string;
  contentSha256: string;
  sourceReadyManifestId: string;
  sourceReadyManifestSha256: string;
  profilePublicationId: string;
  evaluatorCode: string;
  evaluatorVersionId: string;
  evaluatorVersionNumber: number;
  bindingSha256: string;
  sourceCutoffAt: string;
  referenceScopeSha256: string;
  referenceCount: number;
  comparableReferenceCount: number;
  reviewedItemCount: number;
  actorSeparationSha256: string;
  evidenceSha256: string;
  status: 'CLEAN';
  issuedAt: string;
  idempotentReplay: boolean;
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

export type PushDatasetRunTarget = 'PROFILE' | 'EVALUATOR_VERSION';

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
  /** Immutable server-owned target; a profile override remains PROFILE. */
  target: PushDatasetRunTarget;
  evaluatorVersions: Array<{
    evaluatorCode: string;
    evaluatorVersionId: string;
    evaluatorVersion: number;
  }>;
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

export type PushGoldenWorkingEvaluation = {
  programId: string;
  evaluatorCode: string;
  evaluatorVersionId: string;
  profilePublicationId: string;
  datasetRevision: PushDatasetRevision;
  testRun: PushDatasetTestRun;
};

export type PushGoldenWorkingRevisionGate = {
  id: string;
  projectId: string;
  programId: string;
  goldenDatasetId: string;
  datasetRevisionId: string;
  datasetRevision: number;
  datasetContentSha256: string;
  evaluatorCode: string;
  evaluatorVersionId: string;
  profilePublicationId: string;
  testRunId: string;
  state: 'EVALUATING' | 'READINESS_PASSED' | 'READINESS_FAILED';
  failureCode: string | null;
  readiness: null | {
    requiredItems: number;
    immutableItems: number;
    labeledItems: number;
    exactOracleItems: number;
    distinctInputs: number;
    evaluatedItems: number;
    exactDecisionMatches: number;
  };
  revision: number;
  createdAt: string;
  updatedAt: string;
  completedAt: string | null;
  successor?: null | {
    id: string;
    candidateHash: string;
    state: 'CONTROL_PENDING' | 'CONTROL_PREPARING' | 'CONTROL_RUNNING'
      | 'CONTROL_PASSED' | 'CONTROL_FAILED' | 'RELEASED' | 'FAILED';
    controlDatasetId: string | null;
    controlRevisionId: string | null;
    controlRunId: string | null;
    isolationEvidenceHash: string | null;
    decision: 'APPROVED' | 'REJECTED' | null;
    failureCode: string | null;
    releasedRevisionId: string | null;
    releasedContentSha256: string | null;
    releaseHash: string | null;
    revision: number;
    createdAt: string;
    updatedAt: string;
    completedAt: string | null;
  };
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
  operationalRowId?: string;
  ordinal: number;
  name: string;
  input: {
    title: string;
    body: string;
    insightTitle: string | null;
    insightDescription: string | null;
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

export type PushDatasetTestRunItemEvaluatorExchange = PushSemanticExchangeV1;

export type CreatePushDatasetInput = {
  name: string;
  description: string;
} & (
  | {
    purpose: 'HELD_OUT';
    targetEvaluatorCode: string;
    anchorEvaluatorVersionId: string;
  }
  | {
    purpose: Exclude<PushDatasetPurpose, 'HELD_OUT'>;
    targetEvaluatorCode?: never;
    anchorEvaluatorVersionId?: never;
  }
);
export type UpdatePushDatasetInput = Pick<PushDataset, 'name' | 'description'>;
export type CreatePushDatasetItemInput = Omit<Pick<
  PushDatasetItem,
  | 'title'
  | 'description'
  | 'insightTitle'
  | 'insightDescription'
  | 'expectedVerdict'
  | 'evaluatorExpectations'
  | 'labelStatus'
>, 'expectedVerdict'> & { expectedVerdict: PushDatasetVerdict };
export type UpdatePushDatasetItemInput = Omit<CreatePushDatasetItemInput, 'labelStatus'>;

type DatasetResponse = Omit<
  PushDatasetSummary,
  'labeledItemCount' | 'readyRevision'
> & {
  labeledItemCount?: number;
};
type CanonicalDatasetIdentity = {
  targetEvaluatorCode: string | null;
  anchorEvaluatorVersionId: string | null;
};
type CanonicalDatasetCatalogEntry = PushDatasetCatalogEntry & CanonicalDatasetIdentity;
type CanonicalDatasetDetail = PushDatasetDetailResponse & CanonicalDatasetIdentity;
type CanonicalDatasetItem = PushDatasetItemResponse;

const endpoint = (projectId: string, suffix = ''): string => (
  `/api/v1/projects/${encodeURIComponent(projectId)}/push-quality/datasets${suffix}`
);

const qualityEndpoint = (projectId: string, suffix: string): string => (
  `/api/v1/projects/${encodeURIComponent(projectId)}/push-quality${suffix}`
);

class PushDatasetApiError extends Error {
  constructor(
    readonly status: number,
    message: string,
    readonly code: string | null,
    readonly diagnosticReference: string | null,
  ) {
    super(message);
    this.name = 'PushDatasetApiError';
  }
}

export const pushDatasetErrorCode = (error: unknown): string | null => (
  error instanceof PushDatasetApiError ? error.code : null
);

export const isTemporalV3DatasetTestRevision = (
  revision: PushDatasetRevision,
): boolean => Boolean(
  revision.sourceReadyManifestId
  && /^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$/i.test(
    revision.sourceReadyManifestId,
  )
  && revision.sourceReadyManifestSha256
  && /^[a-f0-9]{64}$/i.test(revision.sourceReadyManifestSha256),
);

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
    let code: string | null = null;
    let diagnosticReference: string | null = null;
    try {
      const payload = await response.json() as {
        detail?: string;
        message?: string;
        code?: string;
        diagnosticReference?: string;
        properties?: { code?: string; diagnosticReference?: string };
      };
      detail = payload.detail ?? payload.message ?? detail;
      code = payload.code ?? payload.properties?.code ?? null;
      diagnosticReference = payload.diagnosticReference
        ?? payload.properties?.diagnosticReference
        ?? null;
    } catch {
      // Keep the stable status fallback when the proxy returned no JSON body.
    }
    throw new PushDatasetApiError(
      response.status, detail, code, diagnosticReference,
    );
  }
  if (response.status === 204) return undefined as T;
  return response.json() as Promise<T>;
};

const mapCanonicalItem = (
  datasetId: string,
  item: CanonicalDatasetItem,
): PushDatasetItem => {
  const visibleOracle = item.expectedResultVisible ? item.expectedResult : null;
  return {
    id: item.itemId,
    datasetId,
    title: item.input.title,
    description: item.input.body,
    insightTitle: item.input.insightTitle ?? null,
    insightDescription: item.input.insightDescription ?? null,
    expectedVerdict: visibleOracle?.overallVerdict ?? null,
    oracleVisible: item.expectedResultVisible,
    evaluatorExpectations: (visibleOracle?.evaluatorExpectations ?? [])
      .map(expectation => ({
        code: expectation.evaluatorCode,
        decision: expectation.expectedDecision,
        minimumScore: expectation.expectedScore?.min ?? null,
        maximumScore: expectation.expectedScore?.max ?? null,
        findingCodes: expectation.expectedFindingCodes,
      }))
      .sort((left, right) => left.code.localeCompare(right.code)),
    labelStatus: item.labelStatus,
    reviewState: item.reviewState,
    adjudicationState: item.adjudicationState,
    tags: item.slices,
    revision: item.revision,
    updatedAt: item.updatedAt,
  };
};

const loadItems = async (
  projectId: string,
  datasetId: string,
  revision: number,
): Promise<PushDatasetItem[]> => {
  const items: PushDatasetItem[] = [];
  let page = 0;
  let totalCount: number | null = null;
  while (true) {
    const parameters = new URLSearchParams({
      revision: String(revision),
      page: String(page),
      pageSize: '100',
    });
    const response = await request<PushDatasetItemPageResponse>(endpoint(
      projectId,
      `/${encodeURIComponent(datasetId)}/items?${parameters.toString()}`,
    ));
    if (response.revision !== revision || (totalCount !== null
      && response.totalCount !== totalCount)) {
      throw new Error('PUSH_DATASET_ITEM_PAGE_REVISION_MISMATCH');
    }
    totalCount = response.totalCount;
    items.push(...response.items.map(item => mapCanonicalItem(datasetId, item)));
    if (response.hasMore && response.items.length === 0) {
      throw new Error('PUSH_DATASET_ITEM_PAGE_INCOMPLETE');
    }
    if (!response.hasMore) break;
    page += 1;
  }
  if (items.length !== (totalCount ?? 0)) {
    throw new Error('PUSH_DATASET_ITEM_PAGE_INCOMPLETE');
  }
  return items;
};

const countLabeledItems = (items: readonly PushDatasetItem[]): number => (
  items.filter(item => item.labelStatus !== 'UNLABELED').length
);

const isRecord = (value: unknown): value is Record<string, unknown> => (
  typeof value === 'object' && value !== null
);

const isSchemaReference = (value: unknown): boolean => (
  isRecord(value)
  && typeof value.schemaId === 'string'
  && Number.isInteger(value.version) && Number(value.version) >= 1
  && typeof value.fingerprint === 'string'
  && /^[a-f0-9]{64}$/.test(value.fingerprint)
);

const isSubjectInputField = (value: unknown): boolean => (
  isRecord(value)
  && typeof value.key === 'string'
  && (value.kind === 'TEXT' || value.kind === 'TEXTAREA')
  && typeof value.required === 'boolean'
  && Number.isInteger(value.maxLength) && Number(value.maxLength) >= 1
  && Number(value.maxLength) <= 32_768
);

const requireSubjectSchema = (dataset: DatasetResponse): PushDatasetSubjectSchema => {
  const subject: unknown = dataset.subject;
  if (!isRecord(subject)
    || typeof subject.subjectType !== 'string'
    || !/^[A-Z][A-Z0-9_]{2,95}$/.test(subject.subjectType)
    || !Number.isInteger(subject.adapterVersion) || Number(subject.adapterVersion) < 1
    || !isSchemaReference(subject.inputSchema)
    || !isSchemaReference(subject.expectedOutputSchema)
    || !isSchemaReference(subject.oracleSchema)
    || !isSchemaReference(subject.metricSet)
    || !Array.isArray(subject.inputFields) || subject.inputFields.length === 0
    || !subject.inputFields.every(isSubjectInputField)) {
    throw new Error('PUSH_DATASET_SUBJECT_SCHEMA_INVALID');
  }
  return subject as PushDatasetSubjectSchema;
};

const mapDatasetSummary = (
  dataset: DatasetResponse,
  legacyLabeledItemCount = 0,
): PushDatasetSummary => ({
  ...dataset,
  subject: requireSubjectSchema(dataset),
  labeledItemCount: dataset.labeledItemCount ?? legacyLabeledItemCount,
  readyRevision: null,
});

const mapCatalogSubject = (
  subject: PushDatasetCatalogSubject,
): PushDatasetSubjectSchema => {
  if (!subject || !Array.isArray(subject.inputFields)) {
    throw new Error('PUSH_DATASET_SUBJECT_SCHEMA_INVALID');
  }
  return {
    subjectType: subject.subjectType,
    adapterVersion: subject.adapterVersion,
    inputSchema: { ...subject.inputSchema },
    expectedOutputSchema: { ...subject.expectedOutputSchema },
    oracleSchema: { ...subject.oracleSchema },
    metricSet: { ...subject.metricSet },
    inputFields: subject.inputFields.map(field => ({ ...field })),
  };
};

const mapCatalogDatasetSummary = (
  dataset: CanonicalDatasetCatalogEntry,
): PushDatasetSummary => mapDatasetSummary({
  id: dataset.id,
  projectId: dataset.projectId,
  name: dataset.name,
  description: dataset.description,
  purpose: dataset.purpose,
  status: dataset.status,
  revision: dataset.revision,
  itemCount: dataset.itemCount,
  labeledItemCount: dataset.labeledItemCount,
  createdAt: dataset.createdAt,
  updatedAt: dataset.updatedAt,
  subject: mapCatalogSubject(dataset.subject),
  targetEvaluatorCode: dataset.targetEvaluatorCode,
  anchorEvaluatorVersionId: dataset.anchorEvaluatorVersionId,
  golden: dataset.golden,
});

const canonicalSubjectMatchesCatalog = (
  detail: CanonicalDatasetDetail,
  summary: PushDatasetSummary,
): boolean => {
  const matches = (
    detailReference: CanonicalDatasetDetail['subject']['inputSchema'],
    catalogReference: PushDatasetSubjectSchema['inputSchema'],
  ): boolean => detailReference.id === catalogReference.schemaId
    && detailReference.version === catalogReference.version
    && detailReference.fingerprint === catalogReference.fingerprint;
  return detail.subject.subjectType === summary.subject.subjectType
    && detail.subject.adapterVersion === summary.subject.adapterVersion
    && matches(detail.subject.inputSchema, summary.subject.inputSchema)
    && matches(detail.subject.expectedOutputSchema, summary.subject.expectedOutputSchema)
    && matches(detail.subject.oracleSchema, summary.subject.oracleSchema)
    && matches(detail.subject.metricSet, summary.subject.metricSet);
};

const mapDataset = async (
  projectId: string,
  detail: CanonicalDatasetDetail,
  summary: PushDatasetSummary,
): Promise<PushDataset> => {
  if (summary.id !== detail.datasetId || summary.projectId !== detail.projectId
    || String(summary.purpose) !== detail.purpose
    || (summary.targetEvaluatorCode ?? null) !== detail.targetEvaluatorCode
    || (summary.anchorEvaluatorVersionId ?? null) !== detail.anchorEvaluatorVersionId
    || !canonicalSubjectMatchesCatalog(detail, summary)) {
    throw new Error('PUSH_DATASET_DETAIL_CATALOG_MISMATCH');
  }
  const items = await loadItems(projectId, detail.datasetId, detail.revision);
  return {
    ...summary,
    id: detail.datasetId,
    projectId: detail.projectId,
    name: detail.name,
    description: detail.description,
    status: detail.status,
    revision: detail.revision,
    targetEvaluatorCode: detail.targetEvaluatorCode,
    anchorEvaluatorVersionId: detail.anchorEvaluatorVersionId,
    itemCount: items.length,
    labeledItemCount: countLabeledItems(items),
    items,
  };
};

export const listPushDatasetsMvp = async (
  projectId: string,
): Promise<PushDatasetCatalog> => {
  const catalog = await request<PushDatasetCatalogResponse>(endpoint(projectId));
  return {
    projectId: catalog.projectId,
    datasets: catalog.datasets.map(dataset => mapCatalogDatasetSummary(
      dataset as CanonicalDatasetCatalogEntry,
    )),
    goldenProgramProgress: catalog.goldenProgramProgress,
  };
};

export const getPushDatasetMvp = async (
  projectId: string,
  datasetId: string,
  catalogSummary?: PushDatasetSummary,
): Promise<PushDataset | null> => {
  try {
    const detail = await request<CanonicalDatasetDetail>(endpoint(
      projectId,
      `/${encodeURIComponent(datasetId)}`,
    ));
    const summary = catalogSummary ?? (await listPushDatasetsMvp(projectId))
      .datasets.find(dataset => dataset.id === datasetId);
    if (!summary) return null;
    return mapDataset(projectId, detail, summary);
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
    const item = await request<CanonicalDatasetItem>(endpoint(
      projectId,
      `/${encodeURIComponent(datasetId)}/items/${encodeURIComponent(itemId)}`,
    ));
    return mapCanonicalItem(datasetId, item);
  } catch (error) {
    if (error instanceof PushDatasetApiError && error.status === 404) return null;
    throw error;
  }
};

export const createPushDatasetMvp = async (
  projectId: string,
  input: CreatePushDatasetInput,
): Promise<PushDataset> => {
  if (input.purpose === 'HELD_OUT'
    && (!input.targetEvaluatorCode.trim() || !input.anchorEvaluatorVersionId.trim())) {
    throw new Error('PUSH_DATASET_HELD_OUT_TARGET_REQUIRED');
  }
  const createRequest: PushDatasetCreateRequest = {
    name: input.name,
    description: input.description,
    purpose: input.purpose,
    ...(input.purpose === 'HELD_OUT' ? {
      targetEvaluatorCode: input.targetEvaluatorCode,
      anchorEvaluatorVersionId: input.anchorEvaluatorVersionId,
    } : {}),
  };
  const command = await request<PushDatasetCommand>(endpoint(projectId), {
    method: 'POST',
    body: JSON.stringify(createRequest),
  });
  if (!command.datasetId || !Number.isInteger(command.revision) || command.revision < 1) {
    throw new Error('PUSH_DATASET_CREATE_COMMAND_INVALID');
  }
  const created = await getPushDatasetMvp(projectId, command.datasetId);
  if (!created || created.revision !== command.revision
    || created.purpose !== input.purpose
    || (input.purpose === 'HELD_OUT'
      && (created.targetEvaluatorCode !== input.targetEvaluatorCode
        || created.anchorEvaluatorVersionId !== input.anchorEvaluatorVersionId))
    || (input.purpose !== 'HELD_OUT'
      && (created.targetEvaluatorCode != null || created.anchorEvaluatorVersionId != null))) {
    throw new Error('PUSH_DATASET_CREATE_READBACK_MISMATCH');
  }
  return created;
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
  dataset: Pick<PushDatasetSummary,
    'id' | 'revision' | 'purpose' | 'targetEvaluatorCode' | 'anchorEvaluatorVersionId'>,
  input: CreatePushDatasetItemInput,
): Promise<PushDatasetItem> => {
  const datasetId = dataset.id;
  if (dataset.purpose === 'HELD_OUT'
    && (!dataset.targetEvaluatorCode?.trim()
      || !dataset.anchorEvaluatorVersionId?.trim())) {
    throw new Error('PUSH_DATASET_HELD_OUT_TARGET_UNKNOWN');
  }
  if (dataset.purpose === 'HELD_OUT'
    && (input.evaluatorExpectations.length !== 1
      || input.evaluatorExpectations[0]?.code !== dataset.targetEvaluatorCode)) {
    throw new Error('PUSH_DATASET_HELD_OUT_ORACLE_TARGET_MISMATCH');
  }
  if (input.labelStatus !== 'UNLABELED' && input.labelStatus !== 'LABELED') {
    throw new Error('PUSH_DATASET_INITIAL_LABEL_STATUS_INVALID');
  }
  const createRequest: PushDatasetItemCreateRequest = {
    input: {
      title: input.title,
      body: input.description,
      ...(input.insightTitle ? { insightTitle: input.insightTitle } : {}),
      ...(input.insightDescription ? { insightDescription: input.insightDescription } : {}),
    },
    expectedResult: {
      overallVerdict: input.expectedVerdict,
      evaluatorExpectations: input.evaluatorExpectations.map(expectation => ({
        evaluatorCode: expectation.code,
        expectedDecision: canonicalExpectedDecision(expectation.decision),
        ...(expectation.minimumScore !== null || expectation.maximumScore !== null
          ? { expectedScore: {
            ...(expectation.minimumScore !== null ? { min: expectation.minimumScore } : {}),
            ...(expectation.maximumScore !== null ? { max: expectation.maximumScore } : {}),
          } }
          : {}),
        expectedFindingCodes: expectation.findingCodes,
      })),
    },
    initialLabelStatus: input.labelStatus,
  };
  const command = await request<PushDatasetItemCommand>(endpoint(
    projectId,
    `/${encodeURIComponent(datasetId)}/items`,
  ), {
    method: 'POST',
    headers: { 'If-Match': `"push-dataset-${dataset.revision}"` },
    body: JSON.stringify(createRequest),
  });
  if (command.datasetId !== datasetId || !command.itemId
    || command.revision !== dataset.revision + 1) {
    throw new Error('PUSH_DATASET_ITEM_CREATE_COMMAND_INVALID');
  }
  const [created, refreshedDataset] = await Promise.all([
    getPushDatasetItemMvp(projectId, datasetId, command.itemId),
    getPushDatasetMvp(projectId, datasetId),
  ]);
  if (!created || !refreshedDataset
    || refreshedDataset.revision !== command.revision
    || refreshedDataset.purpose !== dataset.purpose
    || (dataset.purpose === 'HELD_OUT'
      && (refreshedDataset.targetEvaluatorCode !== dataset.targetEvaluatorCode
        || refreshedDataset.anchorEvaluatorVersionId !== dataset.anchorEvaluatorVersionId))
    || !refreshedDataset.items.some(item => item.id === command.itemId)) {
    throw new Error('PUSH_DATASET_ITEM_CREATE_READBACK_MISMATCH');
  }
  return created;
};

const canonicalExpectedDecision = (
  decision: PushDatasetDecision,
): PushDatasetItemCreateRequest['expectedResult']['evaluatorExpectations'][number]['expectedDecision'] => {
  if (decision === 'ABSTAIN') {
    throw new Error('PUSH_DATASET_EXPECTATION_INVALID');
  }
  return decision;
};

export const updatePushDatasetItemMvp = async (
  projectId: string,
  dataset: Pick<PushDatasetSummary,
    'id' | 'revision' | 'purpose' | 'targetEvaluatorCode' | 'anchorEvaluatorVersionId'>,
  item: PushDatasetItem,
  input: UpdatePushDatasetItemInput,
): Promise<PushDatasetItem> => {
  if (dataset.purpose === 'HELD_OUT'
    && (!dataset.targetEvaluatorCode?.trim()
      || !dataset.anchorEvaluatorVersionId?.trim())) {
    throw new Error('PUSH_DATASET_HELD_OUT_TARGET_UNKNOWN');
  }
  if (dataset.purpose === 'HELD_OUT'
    && (input.evaluatorExpectations.length !== 1
      || input.evaluatorExpectations[0]?.code !== dataset.targetEvaluatorCode)) {
    throw new Error('PUSH_DATASET_HELD_OUT_ORACLE_TARGET_MISMATCH');
  }
  const patchRequest: PushDatasetItemPatchRequest = {
    input: {
      title: input.title,
      body: input.description,
      ...(input.insightTitle ? { insightTitle: input.insightTitle } : {}),
      ...(input.insightDescription ? { insightDescription: input.insightDescription } : {}),
    },
    expectedResult: {
      overallVerdict: input.expectedVerdict,
      evaluatorExpectations: input.evaluatorExpectations.map(expectation => ({
        evaluatorCode: expectation.code,
        expectedDecision: canonicalExpectedDecision(expectation.decision),
        ...(expectation.minimumScore !== null || expectation.maximumScore !== null
          ? { expectedScore: {
            ...(expectation.minimumScore !== null ? { min: expectation.minimumScore } : {}),
            ...(expectation.maximumScore !== null ? { max: expectation.maximumScore } : {}),
          } }
          : {}),
        expectedFindingCodes: expectation.findingCodes,
      })),
    },
  };
  const command = await request<PushDatasetItemCommand>(endpoint(
    projectId,
    `/${encodeURIComponent(dataset.id)}/items/${encodeURIComponent(item.id)}`,
  ), {
    method: 'PATCH',
    headers: { 'If-Match': `"push-dataset-${dataset.revision}"` },
    body: JSON.stringify(patchRequest),
  });
  if (command.datasetId !== dataset.id || command.itemId !== item.id
    || command.revision !== dataset.revision + 1) {
    throw new Error('PUSH_DATASET_ITEM_UPDATE_COMMAND_INVALID');
  }
  const refreshed = await getPushDatasetMvp(projectId, dataset.id);
  const readback = refreshed?.items.find(value => value.id === item.id);
  const readbackExpectations = readback?.evaluatorExpectations ?? [];
  const expectationsMatch = readbackExpectations.length === input.evaluatorExpectations.length
    && input.evaluatorExpectations.every(expected => {
      const actual = readbackExpectations.find(value => value.code === expected.code);
      return actual?.decision === expected.decision
        && actual.minimumScore === expected.minimumScore
        && actual.maximumScore === expected.maximumScore
        && actual.findingCodes.length === expected.findingCodes.length
        && actual.findingCodes.every((code, index) => code === expected.findingCodes[index]);
    });
  if (!refreshed || refreshed.revision !== command.revision
    || !readback || readback.revision !== command.revision
    || readback.title !== input.title
    || readback.description !== input.description
    || readback.expectedVerdict !== input.expectedVerdict
    || !expectationsMatch) {
    throw new Error('PUSH_DATASET_ITEM_UPDATE_READBACK_MISMATCH');
  }
  return readback;
};

type PushDatasetReviewContext = Pick<PushDatasetSummary, 'id' | 'revision'>;

const applyItemReviewCommand = async (
  projectId: string,
  dataset: PushDatasetReviewContext,
  itemId: string,
  path: 'label' | 'review' | 'adjudicate',
  body?: PushDatasetReviewRequest | PushDatasetAdjudicateRequest,
): Promise<PushDataset> => {
  const command = await request<PushDatasetItemReviewCommand>(endpoint(
    projectId,
    `/${encodeURIComponent(dataset.id)}/items/${encodeURIComponent(itemId)}/${path}`,
  ), {
    method: 'POST',
    headers: { 'If-Match': `"push-dataset-${dataset.revision}"` },
    ...(body ? { body: JSON.stringify(body) } : {}),
  });
  if (command.datasetId !== dataset.id || command.itemId !== itemId
    || command.revision !== dataset.revision + 1) {
    throw new Error('PUSH_DATASET_ITEM_REVIEW_COMMAND_INVALID');
  }
  const refreshed = await getPushDatasetMvp(projectId, dataset.id);
  const readback = refreshed?.items.find(value => value.id === itemId);
  if (!refreshed || refreshed.revision !== command.revision
    || !readback || readback.revision !== command.revision
    || readback.labelStatus !== command.labelStatus
    || readback.reviewState !== command.reviewState
    || readback.adjudicationState !== command.adjudicationState) {
    throw new Error('PUSH_DATASET_ITEM_REVIEW_READBACK_MISMATCH');
  }
  return refreshed;
};

const requireSafeReviewReasonCode = (reasonCode: string): string => {
  const safeCode = reasonCode.trim();
  if (!/^[A-Z][A-Z0-9_]{0,119}$/.test(safeCode)) {
    throw new Error('PUSH_DATASET_REVIEW_REASON_INVALID');
  }
  return safeCode;
};

export const labelPushDatasetItemMvp = (
  projectId: string,
  dataset: PushDatasetReviewContext,
  itemId: string,
): Promise<PushDataset> => applyItemReviewCommand(
  projectId, dataset, itemId, 'label',
);

export const reviewPushDatasetItemMvp = (
  projectId: string,
  dataset: PushDatasetReviewContext,
  itemId: string,
  decision: PushDatasetReviewDecision,
  reasonCode: string,
): Promise<PushDataset> => applyItemReviewCommand(
  projectId,
  dataset,
  itemId,
  'review',
  {
    decision,
    reasonCode: requireSafeReviewReasonCode(reasonCode),
  },
);

export const adjudicatePushDatasetItemMvp = (
  projectId: string,
  dataset: PushDatasetReviewContext,
  itemId: string,
  reasonCode: string,
): Promise<PushDataset> => applyItemReviewCommand(
  projectId,
  dataset,
  itemId,
  'adjudicate',
  { reasonCode: requireSafeReviewReasonCode(reasonCode) },
);

export const deletePushDatasetItemMvp = (
  projectId: string,
  datasetId: string,
  itemId: string,
  revision: number,
): Promise<void> => request<void>(endpoint(
  projectId,
  `/${encodeURIComponent(datasetId)}/items/${encodeURIComponent(itemId)}`,
), {
  method: 'DELETE',
  headers: { 'If-Match': `"push-dataset-${revision}"` },
});

export const listPushDatasetRevisions = (
  projectId: string,
  datasetId: string,
): Promise<PushDatasetRevisionHistoryResponse> => request(qualityEndpoint(
  projectId,
  `/datasets/${encodeURIComponent(datasetId)}/revisions`,
));

export const listPushDatasetTestRevisions = (
  projectId: string,
  datasetId: string,
): Promise<PushDatasetRevision[]> => request(qualityEndpoint(
  projectId,
  `/datasets/${encodeURIComponent(datasetId)}/test-revisions`,
));

export const createPushDatasetTestRevision = (
  projectId: string,
  datasetId: string,
  datasetRevision: number,
): Promise<PushDatasetRevision> => request(qualityEndpoint(
  projectId,
  `/datasets/${encodeURIComponent(datasetId)}/test-revisions`,
), {
  method: 'POST',
  headers: {
    'If-Match': `"push-dataset-${datasetRevision}"`,
    'Idempotency-Key': idempotencyKey('test-revision'),
  },
});

export const attestPushDatasetRevisionClean = async (
  projectId: string,
  datasetId: string,
  revisionId: string,
  rationale: string,
): Promise<PushDatasetRevision> => {
  const exactRationale = rationale.trim();
  if (!exactRationale || exactRationale.length > 2000) {
    throw new Error('PUSH_DATASET_CONTAMINATION_RATIONALE_INVALID');
  }
  return request(qualityEndpoint(
    projectId,
    `/datasets/${encodeURIComponent(datasetId)}/revisions/${encodeURIComponent(revisionId)}/contamination-attestations`,
  ), {
    method: 'POST',
    headers: { 'Idempotency-Key': idempotencyKey('contamination-attestation') },
    body: JSON.stringify({
      targetStatus: 'CLEAN',
      reasonCode: null,
      rationale: exactRationale,
    }),
  });
};

export const createPushDatasetIndependentControlIsolationReceipt = (
  projectId: string,
  datasetId: string,
  revisionId: string,
  profilePublicationId: string,
): Promise<PushDatasetIndependentControlIsolationReceipt> => request(
  qualityEndpoint(
    projectId,
    `/datasets/${encodeURIComponent(datasetId)}/revisions/${encodeURIComponent(revisionId)}/independent-control-isolation`,
  ),
  {
    method: 'POST',
    headers: { 'Idempotency-Key': idempotencyKey('control-isolation') },
    body: JSON.stringify({ profilePublicationId }),
  },
);

export const launchPushGoldenWorkingEvaluation = (
  projectId: string,
  datasetId: string,
  datasetRevision: number,
): Promise<PushGoldenWorkingEvaluation> => request(qualityEndpoint(
  projectId,
  `/datasets/${encodeURIComponent(datasetId)}/golden-working-evaluations`,
), {
  method: 'POST',
  headers: {
    'If-Match': `"push-dataset-${datasetRevision}"`,
    'Idempotency-Key': idempotencyKey('golden-working-evaluation'),
  },
});

export interface PushGoldenPublication {
  projectId: string;
  datasetId: string;
  evaluatorCode: string;
  datasetStatus: string;
  publishedDatasetId: string | null;
  publishedRevisionId: string | null;
  publication: null | {
    id: string; state: string; candidateDatasetId: string; candidateRevisionId: string;
    evaluatorVersionId: string; controlDatasetId: string | null; controlRevisionId: string | null;
    controlRunId: string | null; decision: string | null; failureCode: string | null;
    releasedRevisionId: string | null; updatedAt: string;
  };
  control: null | {
    id: string; preparationRunId: string; state: string; preparedItems: number; requiredItems: number;
    datasetId: string; revisionId: string | null; testRunId: string | null; completedItems: number | null;
    failureCode: string | null; updatedAt: string;
  };
}

export const getPushGoldenPublication = (
  projectId: string,
  datasetId: string,
): Promise<PushGoldenPublication> => request(qualityEndpoint(
  projectId, `/datasets/${encodeURIComponent(datasetId)}/golden-publication`,
));

export const getPushGoldenWorkingRevisionGate = async (
  projectId: string,
  datasetId: string,
  datasetRevisionId: string,
): Promise<PushGoldenWorkingRevisionGate | null> => {
  try {
    return await request<PushGoldenWorkingRevisionGate>(qualityEndpoint(
      projectId,
      `/datasets/${encodeURIComponent(datasetId)}/revisions/${encodeURIComponent(datasetRevisionId)}/golden-working-gate`,
    ));
  } catch (error) {
    if (error instanceof PushDatasetApiError && error.status === 404) return null;
    throw error;
  }
};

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

export const getPushDatasetTestRunItemEvaluatorExchange = (
  projectId: string,
  runId: string,
  itemId: string,
  evaluatorCode: string,
  signal?: AbortSignal,
): Promise<PushDatasetTestRunItemEvaluatorExchange> => request(
  qualityEndpoint(
    projectId,
    `/dataset-test-runs/${encodeURIComponent(runId)}/items/${encodeURIComponent(itemId)}`
      + `/evaluators/${encodeURIComponent(evaluatorCode)}/exchange`,
  ),
  { cache: 'no-store', signal },
);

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
    evaluatorVersionOverrides?: PushDatasetEvaluatorVersionSelection[];
  },
): Promise<PushDatasetTestRun> => request(qualityEndpoint(
  projectId,
  `/datasets/${encodeURIComponent(datasetId)}/test-runs`,
), {
  method: 'POST',
  headers: { 'Idempotency-Key': idempotencyKey('run') },
  body: JSON.stringify({
    ...input,
    evaluatorVersionOverrides: input.evaluatorVersionOverrides ?? [],
  }),
});

export const launchPushDatasetExactSingleEvaluatorRun = (
  projectId: string,
  datasetId: string,
  input: {
    datasetRevisionId: string;
    profilePublicationId: string;
    evaluatorVersion: PushDatasetEvaluatorVersionSelection;
  },
): Promise<PushDatasetTestRun> => request(qualityEndpoint(
  projectId,
  `/datasets/${encodeURIComponent(datasetId)}/test-runs:exact-single-evaluator`,
), {
  method: 'POST',
  headers: { 'Idempotency-Key': idempotencyKey('exact-single-run') },
  body: JSON.stringify(input),
});

export const launchPushDatasetIndependentControlExactSingleEvaluatorRun = (
  projectId: string,
  datasetId: string,
  input: {
    datasetRevisionId: string;
    profilePublicationId: string;
    evaluatorVersion: PushDatasetEvaluatorVersionSelection;
  },
): Promise<PushDatasetTestRun> => request(qualityEndpoint(
  projectId,
  `/datasets/${encodeURIComponent(datasetId)}/test-runs:exact-single-evaluator:resumable`,
), {
  method: 'POST',
  headers: { 'Idempotency-Key': idempotencyKey('independent-control-run') },
  body: JSON.stringify(input),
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
