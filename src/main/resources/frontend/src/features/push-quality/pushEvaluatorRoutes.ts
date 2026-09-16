const EVALUATOR_CATALOG_PATH = '/ai-agent-testing/push-quality/evaluators';

export type PushEvaluatorDetailTab =
  | 'definition' | 'comments' | 'executions' | 'versions' | 'quality';
export type PushEvaluatorDetailPanel = 'usages' | 'alerts' | 'execution-contract' | 'input-mapping' | 'test-run' | 'forecast';

const DETAIL_TABS: readonly string[] = [
  'definition', 'comments', 'executions', 'versions', 'quality',
];
const SORT_FIELDS: readonly string[] = [
  'label', 'description', 'executionMechanism', 'evaluatorCode', 'familyCode',
  'lifecycleState', 'definitionRevision', 'currentVersionId',
  'productionVersionId', 'createdAt', 'updatedAt',
];

export type PushEvaluatorCatalogContext = {
  query: string;
  lifecycle: string;
  family: string;
  sortField: string;
  sortDesc: boolean;
};

const paramsFrom = (search: string | URLSearchParams) => new URLSearchParams(search);
const lifecycleFrom = (value: string | null) => (
  value && ['ACTIVE', 'DRAFT', 'ARCHIVED'].includes(value) ? value : ''
);
const sortFrom = (value: string | null) => (
  value && SORT_FIELDS.includes(value) ? value : 'label'
);

/** Catalog state is explicit data, never an arbitrary return URL. */
export const parsePushEvaluatorCatalogContext = (
  search: string | URLSearchParams,
): PushEvaluatorCatalogContext => {
  const params = paramsFrom(search);
  return {
    query: params.get('q') ?? params.get('catalogQuery') ?? '',
    lifecycle: lifecycleFrom(params.get('lifecycle') ?? params.get('catalogLifecycle')),
    family: params.get('family') ?? params.get('catalogFamily') ?? '',
    sortField: sortFrom(params.get('sort') ?? params.get('catalogSort')),
    sortDesc: (params.get('desc') ?? params.get('catalogDesc')) === 'true',
  };
};

const setValue = (params: URLSearchParams, key: string, value?: string | null) => {
  if (value) params.set(key, value);
};

const appendCatalogContext = (
  params: URLSearchParams,
  context: Partial<PushEvaluatorCatalogContext> | undefined,
  detail: boolean,
) => {
  if (!context) return;
  setValue(params, detail ? 'catalogQuery' : 'q', context.query);
  setValue(params, detail ? 'catalogLifecycle' : 'lifecycle', lifecycleFrom(context.lifecycle ?? null));
  setValue(params, detail ? 'catalogFamily' : 'family', context.family);
  const sort = sortFrom(context.sortField ?? null);
  if (sort !== 'label') params.set(detail ? 'catalogSort' : 'sort', sort);
  if (context.sortDesc) params.set(detail ? 'catalogDesc' : 'desc', 'true');
};

export const buildPushEvaluatorCatalogHref = ({
  projectId,
  evaluatorCode,
  evaluatorVersionId,
  catalogContext,
}: {
  projectId?: string;
  evaluatorCode?: string;
  evaluatorVersionId?: string;
  catalogContext?: Partial<PushEvaluatorCatalogContext>;
} = {}): string => {
  const params = new URLSearchParams();
  setValue(params, 'projectId', projectId);
  appendCatalogContext(params, catalogContext, false);
  setValue(params, 'peek', evaluatorCode);
  if (evaluatorCode) setValue(params, 'evaluatorVersionId', evaluatorVersionId);
  const query = params.toString();
  return `${EVALUATOR_CATALOG_PATH}${query ? `?${query}` : ''}`;
};

const DETAIL_ID_KEYS = [
  'evaluatorVersionId', 'baseVersionId', 'compareVersionId', 'runId', 'attemptId', 'memberId',
  'testDatasetId', 'testRevisionId', 'testRunId', 'testItemId',
  'executionVersion', 'executionStatus', 'executionProfileId', 'executionRunId',
  'executionFrom', 'executionTo', 'executionType', 'historyRunType', 'historyVersionId', 'historyItemId',
  'contractProfileId', 'contractProfileVersion',
  'forecastDraftId', 'forecastFrom', 'forecastTo',
] as const;
type DetailIds = Partial<Record<typeof DETAIL_ID_KEYS[number], string>>;

export type PushEvaluatorDetailRouteInput = DetailIds & {
  projectId?: string;
  evaluatorCode: string;
  tab?: PushEvaluatorDetailTab;
  panel?: PushEvaluatorDetailPanel | '';
  catalogContext?: Partial<PushEvaluatorCatalogContext>;
};

/** New entry points always name their tab; only legacy URLs default to quality. */
export const buildPushEvaluatorDetailHref = (
  input: PushEvaluatorDetailRouteInput,
): string => {
  const params = new URLSearchParams();
  setValue(params, 'projectId', input.projectId);
  params.set('tab', input.tab ?? 'definition');
  DETAIL_ID_KEYS.forEach(key => setValue(params, key, input[key]));
  setValue(params, 'panel', input.panel);
  appendCatalogContext(params, input.catalogContext, true);
  return `${EVALUATOR_CATALOG_PATH}/${encodeURIComponent(input.evaluatorCode)}?${params}`;
};

export const parsePushEvaluatorDetailRoute = (search: string | URLSearchParams) => {
  const params = paramsFrom(search);
  const requestedTab = params.get('tab');
  const tab: PushEvaluatorDetailTab = requestedTab === null
    ? 'quality'
    : DETAIL_TABS.includes(requestedTab)
      ? requestedTab as PushEvaluatorDetailTab
      : 'definition';
  const panel = params.get('panel');
  return {
    projectId: params.get('projectId') ?? '',
    tab,
    panel: panel === 'usages' || panel === 'alerts' || panel === 'execution-contract' || panel === 'input-mapping' || panel === 'test-run' || panel === 'forecast'
      ? panel as PushEvaluatorDetailPanel : '',
    ...Object.fromEntries(DETAIL_ID_KEYS.map(key => [key, params.get(key) ?? ''])) as Record<
      typeof DETAIL_ID_KEYS[number], string
    >,
    catalogContext: parsePushEvaluatorCatalogContext(params),
  };
};
