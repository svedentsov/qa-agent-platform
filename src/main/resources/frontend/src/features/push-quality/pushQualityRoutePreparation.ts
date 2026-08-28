import type {
  QueryClient,
  QueryKey,
} from '@tanstack/react-query';
import type { NavigationPreparationRequest } from '../../hooks/useRouter';
import { loadRouteModuleWithRecovery } from '../../routing/routeModuleRecovery';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import { matchPushQualityRowNextRoute } from './pushQualityRowNextRoute';
import { matchPushQualityRunRoute } from './pushQualityRunRoute';
import { matchPushQualityTriageRoute } from './pushQualityTriageRoute';

const PUSH_QUALITY_ROOT = '/ai-agent-testing/push-quality';

export type PushQualityPreparedRoute = {
  kind:
    | 'audits'
    | 'datasets'
    | 'dictionaries'
    | 'control-room'
    | 'investigation'
    | 'calendar'
    | 'dynamics'
    | 'regressions'
    | 'efficiency'
    | 'stability'
    | 'transitions'
    | 'coverage'
    | 'matrix'
    | 'related-issues'
    | 'health'
    | 'evaluator-detail'
    | 'evaluator-comparison'
    | 'annotation-batch'
    | 'evaluators'
    | 'operations'
    | 'overview'
    | 'personalization'
    | 'profiles'
    | 'references'
    | 'row-next'
    | 'triage'
    | 'run';
  pathname: string;
  search: string;
  evaluatorCode?: string;
  comparisonId?: string;
  batchId?: string;
  familyId?: string;
  profileDraftId?: string;
  profileVersion?: number;
  rowEvaluationId?: string;
  rowId?: string;
  runId?: string;
};

const parseTarget = (target: string): URL => (
  new URL(target, globalThis.location?.origin ?? 'http://localhost')
);

export const matchPushQualityPreparedRoute = (
  target: string,
): PushQualityPreparedRoute | null => {
  const url = parseTarget(target);
  const { pathname, search } = url;
  if (pathname === PUSH_QUALITY_ROOT
    || pathname === `${PUSH_QUALITY_ROOT}/overview`) {
    return { kind: 'overview', pathname, search };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/operations`) {
    return { kind: 'operations', pathname, search };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/control-room`) {
    return { kind: 'control-room', pathname, search };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/investigation`) {
    return { kind: 'investigation', pathname, search };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/calendar`) {
    return { kind: 'calendar', pathname, search };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/dynamics`) {
    return { kind: 'dynamics', pathname, search };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/regressions`) {
    return { kind: 'regressions', pathname, search };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/efficiency`) {
    return { kind: 'efficiency', pathname, search };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/stability`) {
    return { kind: 'stability', pathname, search };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/transitions`) {
    return { kind: 'transitions', pathname, search };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/health`) {
    return { kind: 'health', pathname, search };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/coverage`) {
    return { kind: 'coverage', pathname, search };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/check-matrix`) {
    return { kind: 'matrix', pathname, search };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/related-issues`) {
    return { kind: 'related-issues', pathname, search };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/audits`) {
    return { kind: 'audits', pathname, search };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/datasets`
    || pathname.startsWith(`${PUSH_QUALITY_ROOT}/datasets/`)) {
    return { kind: 'datasets', pathname, search };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/templates`) {
    return { kind: 'evaluators', pathname, search };
  }
  const evaluatorComparison = pathname.match(
    /^\/ai-agent-testing\/push-quality\/evaluators\/([^/]+)\/quality-comparisons\/([^/]+)\/?$/,
  );
  if (evaluatorComparison) {
    return {
      kind: 'evaluator-comparison',
      pathname,
      search,
      evaluatorCode: decodeURIComponent(evaluatorComparison[1]),
      comparisonId: decodeURIComponent(evaluatorComparison[2]),
    };
  }
  const annotationBatch = pathname.match(
    /^\/ai-agent-testing\/push-quality\/annotation-batches\/([^/]+)\/?$/,
  );
  if (annotationBatch) {
    return {
      kind: 'annotation-batch',
      pathname,
      search,
      batchId: decodeURIComponent(annotationBatch[1]),
    };
  }
  const evaluatorDetail = pathname.match(
    /^\/ai-agent-testing\/push-quality\/evaluators\/([^/]+)\/?$/,
  );
  if (evaluatorDetail) {
    return {
      kind: 'evaluator-detail',
      pathname,
      search,
      evaluatorCode: decodeURIComponent(evaluatorDetail[1]),
    };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/evaluators`) {
    return { kind: 'evaluators', pathname, search };
  }
  const profileDraft = pathname.match(
    /^\/ai-agent-testing\/push-quality\/profiles\/drafts\/([^/]+)\/?$/,
  );
  if (profileDraft) {
    return {
      kind: 'profiles',
      pathname,
      search,
      profileDraftId: decodeURIComponent(profileDraft[1]),
    };
  }
  const profileVersion = pathname.match(
    /^\/ai-agent-testing\/push-quality\/profiles\/([^/]+)\/versions\/([1-9][0-9]*)\/?$/,
  );
  if (profileVersion) {
    return {
      kind: 'profiles',
      pathname,
      search,
      familyId: decodeURIComponent(profileVersion[1]),
      profileVersion: Number(profileVersion[2]),
    };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/profiles`
    || pathname === `${PUSH_QUALITY_ROOT}/profiles/`
    || pathname === `${PUSH_QUALITY_ROOT}/profiles/new`
    || pathname === `${PUSH_QUALITY_ROOT}/profiles/new/`) {
    return { kind: 'profiles', pathname, search };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/references`) {
    return { kind: 'references', pathname, search };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/dictionaries`) {
    return { kind: 'dictionaries', pathname, search };
  }
  if (pathname === `${PUSH_QUALITY_ROOT}/personalization`) {
    return { kind: 'personalization', pathname, search };
  }

  const triage = matchPushQualityTriageRoute(pathname);
  if (triage) {
    return {
      kind: 'triage',
      pathname,
      search,
      ...triage,
    };
  }
  const nextRow = matchPushQualityRowNextRoute(pathname);
  if (nextRow) {
    return {
      kind: 'row-next',
      pathname,
      search,
      ...nextRow,
    };
  }
  const run = matchPushQualityRunRoute(pathname);
  if (run) {
    return {
      kind: 'run',
      pathname,
      search,
      ...run,
    };
  }
  return null;
};

type TimedPushQualityRoute = 'operations' | 'overview';

const preparedWindowTo = new Map<string, string>();

const windowReservationKey = (
  kind: TimedPushQualityRoute,
  pathname: string,
  search: string,
): string => `${kind}:${pathname}${search}`;

export const reservePreparedPushQualityWindowTo = (
  kind: TimedPushQualityRoute,
  pathname: string,
  search: string,
  value = new Date().toISOString(),
): string => {
  const key = windowReservationKey(kind, pathname, search);
  preparedWindowTo.set(key, value);
  if (preparedWindowTo.size > 8) {
    const oldest = preparedWindowTo.keys().next().value;
    if (oldest) preparedWindowTo.delete(oldest);
  }
  return value;
};

export const getPreparedPushQualityWindowTo = (
  kind: TimedPushQualityRoute,
  pathname: string,
  search: string,
): string => preparedWindowTo.get(
  windowReservationKey(kind, pathname, search),
) ?? new Date().toISOString();

export const clearPreparedPushQualityWindowsForTests = (): void => {
  preparedWindowTo.clear();
};

const ensureQuery = async <T>(
  queryClient: QueryClient,
  queryKey: QueryKey,
  queryFn: () => Promise<T>,
): Promise<T | undefined> => {
  try {
    return await queryClient.ensureQueryData({
      queryKey,
      queryFn,
      retry: false,
    });
  } catch {
    // The target owns its normal error state. Preparation only prevents a
    // successful navigation from flashing an avoidable loading placeholder.
    return undefined;
  }
};

type PushProject = {
  id: string;
  name: string;
};

const prepareProject = async (
  queryClient: QueryClient,
  route: PushQualityPreparedRoute,
): Promise<{ projectId: string; projects: PushProject[] }> => {
  const [{ listPushEvaluationProjects }, queryKeys] = await Promise.all([
    import('./api'),
    import('./pushQualityQueryKeys'),
  ]);
  const projects = await ensureQuery(
    queryClient,
    queryKeys.pushQualityKeys.projects(),
    listPushEvaluationProjects,
  ) ?? [];
  const requested = new URLSearchParams(route.search).get('projectId') ?? '';
  const stored = useTestCasesStore.getState().selectedProjectId;
  const projectId = queryKeys.resolvePushQualityProjectId(
    requested,
    '',
    stored,
    projects,
  ) || requested || stored || '';
  return { projectId, projects };
};

const warmRouteModule = (
  route: PushQualityPreparedRoute,
): Promise<unknown> => {
  switch (route.kind) {
    case 'overview':
      return import('./PushOperationsOverviewPage');
    case 'operations':
      return import('./PushOperationalDashboardPage');
    case 'control-room':
      return import('./PushQualityControlRoomPage');
    case 'investigation':
      return import('./PushQualityInvestigationPage');
    case 'calendar':
      return import('./PushQualityCalendarPage');
    case 'dynamics':
      return import('./PushQualityDynamicsPage');
    case 'regressions':
      return import('./PushQualityRegressionPage');
    case 'efficiency':
      return import('./PushQualityEfficiencyPage');
    case 'stability':
      return import('./PushQualityStabilityPage');
    case 'transitions':
      return import('./PushQualityTransitionsPage');
    case 'health':
      return import('./PushEvaluatorHealthPage');
    case 'coverage':
      return import('./PushCoverageDebuggerPage');
    case 'matrix':
      return import('./PushCheckRunMatrixPage');
    case 'related-issues':
      return import('./PushProblemAssociationsPage');
    case 'audits':
    case 'run':
      return import('./PushQualityPage');
    case 'profiles':
      return import('./PushProfileBuilderPage');
    case 'evaluators':
      return import('./PushEvaluatorLibraryPage');
    case 'datasets':
      return import('./PushDatasetsPage');
    case 'evaluator-detail':
      return import('./PushEvaluatorDetailPage');
    case 'evaluator-comparison':
      return import('./PushEvaluatorQualityComparisonPage');
    case 'annotation-batch':
      return import('./PushQualityAnnotationPage');
    case 'references':
      return import('./PushReferenceSnapshotsPage');
    case 'dictionaries':
      return import('./PushDictionariesPage');
    case 'personalization':
      return import('./PushPersonalizationLabPage');
    case 'row-next':
      return import('./PushQualityRowNextPage');
    case 'triage':
      return import('./PushAuditTriagePage');
  }
};

const prepareProfiles = async (
  queryClient: QueryClient,
  route: PushQualityPreparedRoute,
  projectId: string,
): Promise<void> => {
  if (!projectId) return;
  const [api, keys, evaluatorApi, qualityKeys] = await Promise.all([
    import('./pushProfileApi'),
    import('./pushProfileQueryKeys'),
    import('./pushEvaluatorApi'),
    import('./pushQualityQueryKeys'),
  ]);
  const work: Array<Promise<unknown>> = [
    ensureQuery(
      queryClient,
      keys.pushProfileKeys.catalog(projectId),
      () => api.getPushProfileCatalog(projectId),
    ),
    ensureQuery(
      queryClient,
      keys.pushProfileKeys.capabilities(projectId),
      () => api.getPushProfileCapabilities(projectId),
    ),
  ];
  if (route.profileDraftId) {
    work.push(
      ensureQuery(
        queryClient,
        keys.pushProfileKeys.draft(projectId, route.profileDraftId),
        () => api.getPushProfileDraft(projectId, route.profileDraftId!),
      ),
      ensureQuery(
        queryClient,
        qualityKeys.pushQualityKeys.evaluatorCatalog(projectId, {
          limit: 100,
          lifecycle: 'ACTIVE',
        }),
        () => evaluatorApi.listPushEvaluators(projectId, {
          limit: 100,
          lifecycle: 'ACTIVE',
        }),
      ),
    );
  } else if (route.familyId && route.profileVersion) {
    work.push(
      ensureQuery(
        queryClient,
        keys.pushProfileKeys.version(
          projectId,
          route.familyId,
          route.profileVersion,
        ),
        () => api.getPushProfileVersion(
          projectId,
          route.familyId!,
          route.profileVersion!,
        ),
      ),
      ensureQuery(
        queryClient,
        keys.pushProfileKeys.versions(projectId, route.familyId),
        () => api.listPushProfileVersions(projectId, route.familyId!),
      ),
      ensureQuery(
        queryClient,
        qualityKeys.pushQualityKeys.evaluatorCatalog(projectId, {
          limit: 100,
          lifecycle: 'ALL',
        }),
        () => evaluatorApi.listPushEvaluators(projectId, {
          limit: 100,
          lifecycle: 'ALL',
        }),
      ),
    );
  } else if (!route.pathname.endsWith('/new')
    && !route.pathname.endsWith('/new/')) {
    work.push(ensureQuery(
      queryClient,
      keys.pushProfileKeys.families(projectId),
      () => api.listPushProfileFamilies(projectId),
    ));
  }
  await Promise.all(work);
};

const DICTIONARY_TYPES = [
  'COUNTRY_POLICY',
  'HOLIDAY_POLICY',
  'LEGAL_REFERENCE',
  'EMOJI_COMPATIBILITY_POLICY',
  'PRODUCT_CATALOG',
  'EDITORIAL_LEXICON',
  'PAIN_WORD_LIST',
  'BRAND_DICTIONARY',
  'WORD_REPLACEMENTS',
  'EXCEPTIONS',
  'EMOJI_ALLOWLIST',
] as const;

const prepareDictionaries = async (
  queryClient: QueryClient,
  projectId: string,
): Promise<void> => {
  if (!projectId) return;
  const [api, keys] = await Promise.all([
    import('./pushProfileApi'),
    import('./pushProfileQueryKeys'),
  ]);
  await Promise.all([
    ensureQuery(
      queryClient,
      keys.pushProfileKeys.catalog(projectId),
      () => api.getPushProfileCatalog(projectId),
    ),
    ensureQuery(
      queryClient,
      keys.pushProfileKeys.capabilities(projectId),
      () => api.getPushProfileCapabilities(projectId),
    ),
    ensureQuery(
      queryClient,
      keys.pushProfileKeys.dictionaries(projectId),
      () => api.listPushProjectDictionaries(projectId),
    ),
    ...DICTIONARY_TYPES.map(type => ensureQuery(
      queryClient,
      keys.pushProfileKeys.dictionaryVersions(projectId, type),
      () => api.listPushProjectDictionaryVersions(projectId, type),
    )),
  ]);
};

const prepareReferences = async (
  queryClient: QueryClient,
  projectId: string,
): Promise<void> => {
  if (!projectId) return;
  const [api, keys] = await Promise.all([
    import('./api'),
    import('./pushQualityQueryKeys'),
  ]);
  await ensureQuery(
    queryClient,
    keys.pushQualityKeys.referenceSnapshots(projectId),
    () => api.listPushReferenceSnapshots(projectId),
  );
};

const preparePersonalization = async (
  queryClient: QueryClient,
  projectId: string,
): Promise<void> => {
  if (!projectId) return;
  const [api, keys] = await Promise.all([
    import('./api'),
    import('./pushQualityQueryKeys'),
  ]);
  await Promise.all([
    ensureQuery(
      queryClient,
      keys.pushQualityKeys.personalizationContexts(projectId),
      () => api.listPushUserContexts(projectId),
    ),
    ensureQuery(
      queryClient,
      keys.pushQualityKeys.personalizationActions(projectId),
      () => api.listPushPersonalizationActions(projectId),
    ),
    ensureQuery(
      queryClient,
      keys.pushQualityKeys.personalizationExperiments(projectId),
      () => api.listPushPersonalizationExperiments(projectId),
    ),
  ]);
};

const prepareEvaluatorLibrary = async (
  queryClient: QueryClient,
  _route: PushQualityPreparedRoute,
  _projectId: string,
): Promise<void> => {
  const globalEvaluatorApi = await import('./pushGlobalEvaluatorApi');
  await ensureQuery(
    queryClient,
    ['push-quality', 'global-evaluator-catalog'],
    globalEvaluatorApi.listGlobalPushEvaluators,
  );
};

const prepareEvaluatorDetail = async (
  queryClient: QueryClient,
  _projectId: string,
  _evaluatorCode: string,
): Promise<void> => {
  const globalEvaluatorApi = await import('./pushGlobalEvaluatorApi');
  await ensureQuery(
    queryClient,
    ['push-quality', 'global-evaluator-catalog'],
    globalEvaluatorApi.listGlobalPushEvaluators,
  );
};

const prepareDatasets = async (
  queryClient: QueryClient,
  route: PushQualityPreparedRoute,
  projectId: string,
): Promise<void> => {
  if (!projectId) return;
  const [store, keys, datasetRoute] = await Promise.all([
    import('./pushDatasetMvpStore'),
    import('./pushQualityQueryKeys'),
    import('./pushDatasetRoute'),
  ]);
  const match = datasetRoute.matchPushDatasetRoute(route.pathname);
  if (!match) return;
  if (match.kind === 'catalog') {
    await ensureQuery(
      queryClient,
      keys.pushQualityKeys.datasets(projectId),
      () => store.listPushDatasetsMvp(projectId),
    );
    return;
  }

  if (match.kind === 'item') {
    await ensureQuery(
      queryClient,
      keys.pushQualityKeys.dataset(projectId, match.datasetId),
      () => store.getPushDatasetMvp(projectId, match.datasetId),
    );
    return;
  }

  const [api, profilePublicationApi] = await Promise.all([
    import('./api'),
    import('./pushEvaluatorProfileV1Api'),
  ]);
  const [dataset, profiles] = await Promise.all([
    ensureQuery(
      queryClient,
      keys.pushQualityKeys.dataset(projectId, match.datasetId),
      () => store.getPushDatasetMvp(projectId, match.datasetId),
    ),
    ensureQuery(
      queryClient,
      ['push-dataset-profiles', projectId],
      () => api.listPushEvaluationProfiles(projectId),
    ),
    ensureQuery(
      queryClient,
      ['push-dataset-revisions', projectId, match.datasetId],
      () => store.listPushDatasetRevisions(projectId, match.datasetId),
    ),
    ensureQuery(
      queryClient,
      ['push-dataset-test-runs', projectId, match.datasetId],
      () => store.listPushDatasetTestRuns(projectId, match.datasetId),
    ),
  ]);
  if (!dataset) return;
  const selectedProfile = profiles?.find(profile => profile.defaultProfile)
    ?? profiles?.[0];
  if (!selectedProfile) return;
  await ensureQuery(
    queryClient,
    [
      'push-dataset-profile-publication',
      projectId,
      selectedProfile.id,
      selectedProfile.version,
    ],
    () => profilePublicationApi.getPushEvaluatorProfileV1Publication(
      projectId,
      selectedProfile.id,
      selectedProfile.version,
    ),
  );
};

const prepareAudits = async (
  queryClient: QueryClient,
  route: PushQualityPreparedRoute,
  projectId: string,
  projects: PushProject[],
): Promise<void> => {
  const [api, keys, contract, evaluatorApi, globalEvaluatorApi] = await Promise.all([
    import('./api'),
    import('./pushQualityQueryKeys'),
    import('./pushQualityApiContract.generated'),
    import('./pushEvaluatorApi'),
    import('./pushGlobalEvaluatorApi'),
  ]);
  if (route.kind === 'run' && route.runId) {
    const run = await ensureQuery(
      queryClient,
      keys.pushQualityKeys.run(route.runId),
      () => api.getPushEvaluationStatus(route.runId!),
    );
    const runProjectId = run?.projectId ?? projectId;
    if (runProjectId) {
      const work: Array<Promise<unknown>> = [
        ensureQuery(
          queryClient,
          keys.pushQualityKeys.profiles(runProjectId),
          () => api.listPushEvaluationProfiles(runProjectId),
        ),
        ensureQuery(
          queryClient,
          keys.pushQualityKeys.referenceSnapshots(runProjectId),
          () => api.listPushReferenceSnapshots(runProjectId),
        ),
      ];
      if (run?.evaluatorPlan?.bindings.length) {
        const filters = {
          lifecycle: 'ALL' as const,
          sort: 'POLICY_ORDER' as const,
          limit: 200,
          offset: 0,
        };
        work.push(
          ensureQuery(
            queryClient,
            keys.pushQualityKeys.evaluatorCatalog(runProjectId, filters),
            () => evaluatorApi.listPushEvaluators(runProjectId, filters),
          ),
          ensureQuery(
            queryClient,
            ['push-evaluator-template-catalog'],
            globalEvaluatorApi.listGlobalPushEvaluators,
          ),
        );
      }
      await Promise.all(work);
    }
    return;
  }

  const pageSize = contract.PUSH_QUALITY_PAGE_LIMITS.history.uiDefault;
  const allProjects = new URLSearchParams(route.search).get('scope') === 'all';
  const work: Array<Promise<unknown>> = [ensureQuery(
    queryClient,
    ['token-costs'],
    api.getTokenCosts,
  )];
  if (allProjects) {
    const signature = [...projects]
      .sort((left, right) => left.id.localeCompare(right.id))
      .map(project => `${project.id}:${project.name}`)
      .join('|');
    work.push(ensureQuery(
      queryClient,
      keys.pushQualityKeys.systemHistory(signature, 0, pageSize),
      () => api.listPushEvaluationHistoryAcrossProjects(projects, 0, pageSize),
    ));
  } else if (projectId) {
    work.push(
      ensureQuery(
        queryClient,
        keys.pushQualityKeys.profiles(projectId),
        () => api.listPushEvaluationProfiles(projectId),
      ),
      ensureQuery(
        queryClient,
        keys.pushQualityKeys.referenceSnapshots(projectId),
        () => api.listPushReferenceSnapshots(projectId),
      ),
      ensureQuery(
        queryClient,
        keys.pushQualityKeys.history(projectId, 0, pageSize),
        () => api.listPushEvaluationHistory(projectId, 0, pageSize),
      ),
    );
  }
  await Promise.all(work);
};

const prepareRow = async (
  queryClient: QueryClient,
  route: PushQualityPreparedRoute,
): Promise<void> => {
  if (!route.runId || !route.rowId) return;
  const [api, keys] = await Promise.all([
    import('./api'),
    import('./pushQualityQueryKeys'),
  ]);
  await ensureQuery(
    queryClient,
    keys.pushQualityKeys.row(
      route.runId,
      route.rowId,
      route.rowEvaluationId,
    ),
    () => api.getPushRowDetail(
      route.runId!,
      route.rowId!,
      route.rowEvaluationId,
    ),
  );
};

const overviewWindow = (
  search: string,
  toValue: string,
): {
  comparisonMode: 'prevPeriod' | 'none';
  from: string;
  granularity: '5m' | '15m' | 'hour' | 'day' | 'week';
  modelName: string;
  to: string;
  windowDays: 7 | 30 | 90;
} => {
  const params = new URLSearchParams(search);
  const requestedDays = Number(params.get('windowDays'));
  const windowDays = requestedDays === 30 || requestedDays === 90
    ? requestedDays : 7;
  const requestedGranularity = params.get('granularity');
  const granularity = requestedGranularity === '5m'
    || requestedGranularity === '15m'
    || requestedGranularity === 'hour'
    || requestedGranularity === 'week'
    ? requestedGranularity : 'day';
  const comparisonMode = params.get('compare') === 'none'
    ? 'none' : 'prevPeriod';
  const to = new Date(toValue);
  const from = new Date(to);
  from.setUTCDate(from.getUTCDate() - windowDays);
  return {
    comparisonMode,
    from: from.toISOString(),
    granularity,
    modelName: params.get('model')?.trim() ?? '',
    to: to.toISOString(),
    windowDays,
  };
};

const prepareOverview = async (
  queryClient: QueryClient,
  route: PushQualityPreparedRoute,
  projectId: string,
): Promise<void> => {
  const params = new URLSearchParams(route.search);
  const allProjects = params.get('scope') === 'all';
  if (!projectId && !allProjects) return;
  const to = reservePreparedPushQualityWindowTo(
    'overview',
    route.pathname,
    route.search,
  );
  const window = overviewWindow(route.search, to);
  const compareDuration = Date.parse(window.to) - Date.parse(window.from);
  const compareTo = new Date(window.from);
  const compareFrom = new Date(compareTo.getTime() - compareDuration);
  const metricsScopeKey = allProjects ? 'all-projects' : projectId;
  const granularityCodes = {
    '5m': '5m',
    '15m': '15m',
    hour: '1h',
    day: '1d',
    week: '1w',
  } as const;
  const [api, keys, riskModule, economicsModule, settingsModule] = await Promise.all([
    import('./api'),
    import('./pushQualityQueryKeys'),
    import('../agentops/governance/api/agentOpsGovernanceMetricRiskDashboardApi'),
    import('../agentops/observability/api/observabilityApi'),
    import('../models/api/modelsApi'),
  ]);
  const loadRisk = (modelName: string) => (
    riskModule.agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard(
      'push_content_canonical_score',
      {
        ...(projectId ? { projectId } : {}),
        agentName: 'push-content-quality-gate',
        start: window.from,
        end: window.to,
        ...(window.comparisonMode === 'prevPeriod' ? {
          compareStart: compareFrom.toISOString(),
          compareEnd: compareTo.toISOString(),
        } : {}),
        ...(modelName ? { modelName } : {}),
        granularity: granularityCodes[window.granularity],
        limit: Math.max(20, window.windowDays + 1),
      },
    )
  );
  const loadEconomics = (modelName: string) => (
    economicsModule.observabilityApi.getCostPerformanceDashboard({
      start: window.from,
      end: window.to,
      ...(window.comparisonMode === 'prevPeriod' ? {
        compareStart: compareFrom.toISOString(),
        compareEnd: compareTo.toISOString(),
      } : {}),
      granularity: window.granularity,
      ...(projectId ? { projectId } : {}),
      ...(allProjects ? { scope: 'push-quality' } : {}),
      ...(modelName ? { model: modelName } : {}),
    })
  );
  const work: Array<Promise<unknown>> = [
    ensureQuery(queryClient, ['systemSettings'], settingsModule.getSystemSettings),
    ensureQuery(
      queryClient,
      [
        'push-quality-agentops-risk',
        'push_content_canonical_score',
        metricsScopeKey,
        window.from,
        window.to,
        window.granularity,
        window.comparisonMode,
        'all-models',
      ],
      () => loadRisk(''),
    ),
    ensureQuery(
      queryClient,
      [
        'push-quality-overview-economics',
        metricsScopeKey,
        window.from,
        window.to,
        window.granularity,
        window.comparisonMode,
        'all-models',
      ],
      () => loadEconomics(''),
    ),
  ];
  if (projectId) {
    work.push(ensureQuery(
      queryClient,
      keys.pushQualityKeys.operationalDashboard(
        projectId,
        window.from,
        window.to,
      ),
      () => api.getPushOperationalDashboard(
        projectId,
        window.from,
        window.to,
      ),
    ));
  }
  if (window.modelName) {
    work.push(
      ensureQuery(
        queryClient,
        [
          'push-quality-agentops-risk',
          'push_content_canonical_score',
          metricsScopeKey,
          window.from,
          window.to,
          window.granularity,
          window.comparisonMode,
          window.modelName,
        ],
        () => loadRisk(window.modelName),
      ),
      ensureQuery(
        queryClient,
        [
          'push-quality-overview-economics',
          metricsScopeKey,
          window.from,
          window.to,
          window.granularity,
          window.comparisonMode,
          window.modelName,
        ],
        () => loadEconomics(window.modelName),
      ),
    );
  }
  await Promise.all(work);
};

const prepareOperations = async (
  queryClient: QueryClient,
  route: PushQualityPreparedRoute,
  projectId: string,
): Promise<void> => {
  if (!projectId) return;
  const params = new URLSearchParams(route.search);
  const requestedDays = Number(params.get('windowDays'));
  const windowDays = requestedDays === 7 || requestedDays === 90
    ? requestedDays : 30;
  const toValue = reservePreparedPushQualityWindowTo(
    'operations',
    route.pathname,
    route.search,
  );
  const to = new Date(toValue);
  const from = new Date(to);
  from.setUTCDate(from.getUTCDate() - windowDays);
  const duration = to.getTime() - from.getTime();
  const compareTo = new Date(from);
  const compareFrom = new Date(compareTo.getTime() - duration);
  const [api, keys, riskModule] = await Promise.all([
    import('./api'),
    import('./pushQualityQueryKeys'),
    import('../agentops/governance/api/agentOpsGovernanceMetricRiskDashboardApi'),
  ]);
  await Promise.all([
    ensureQuery(
      queryClient,
      keys.pushQualityKeys.operationalDashboard(
        projectId,
        from.toISOString(),
        to.toISOString(),
      ),
      () => api.getPushOperationalDashboard(
        projectId,
        from.toISOString(),
        to.toISOString(),
      ),
    ),
    ensureQuery(
      queryClient,
      [
        'push-quality-agentops-risk',
        'push_content_canonical_score',
        projectId,
        from.toISOString(),
        to.toISOString(),
      ],
      () => riskModule.agentOpsGovernanceMetricRiskDashboardApi
        .getMetricRiskDashboard('push_content_canonical_score', {
          projectId,
          agentName: 'push-content-quality-gate',
          start: from.toISOString(),
          end: to.toISOString(),
          compareStart: compareFrom.toISOString(),
          compareEnd: compareTo.toISOString(),
          granularity: '1d',
          limit: 20,
        }),
    ),
  ]);
};

const prepareCalendar = async (
  queryClient: QueryClient,
  route: PushQualityPreparedRoute,
  projectId: string,
): Promise<void> => {
  if (!projectId) return;
  const params = new URLSearchParams(route.search);
  const requestedDays = Number(params.get('windowDays'));
  const windowDays = requestedDays === 7 || requestedDays === 30
    ? requestedDays : 90;
  const requestedScope = params.get('runScope');
  const runScope = requestedScope === 'all' || requestedScope === 'corrections'
    ? requestedScope : 'batch';
  const requestedMetric = params.get('metric');
  const metric = requestedMetric === 'review-block-rate'
    || requestedMetric === 'near-duplicate-rate'
    || requestedMetric === 'execution-completeness'
    ? requestedMetric : 'overall-score';
  let browserTimeZone = 'Europe/Moscow';
  try {
    browserTimeZone = Intl.DateTimeFormat().resolvedOptions().timeZone || browserTimeZone;
  } catch {
    // The stable product fallback keeps route preparation available in limited runtimes.
  }
  const filters = {
    windowDays,
    timeZone: params.get('timeZone') || browserTimeZone,
    runScope,
    metric,
  } as const;
  const [api, keys] = await Promise.all([
    import('./api'),
    import('./pushQualityQueryKeys'),
  ]);
  await ensureQuery(
    queryClient,
    keys.pushQualityKeys.calendar(projectId, filters),
    () => api.getPushQualityCalendar(projectId, filters),
  );
};

const prepareRouteData = async (
  queryClient: QueryClient,
  route: PushQualityPreparedRoute,
): Promise<void> => {
  if (route.kind === 'row-next') {
    await prepareRow(queryClient, route);
    return;
  }
  if (route.kind === 'investigation') {
    return;
  }
  if (route.kind === 'evaluator-comparison' || route.kind === 'annotation-batch') {
    return;
  }
  const { projectId, projects } = await prepareProject(queryClient, route);
  switch (route.kind) {
    case 'profiles':
      await prepareProfiles(queryClient, route, projectId);
      return;
    case 'dictionaries':
      await prepareDictionaries(queryClient, projectId);
      return;
    case 'references':
      await prepareReferences(queryClient, projectId);
      return;
    case 'personalization':
      await preparePersonalization(queryClient, projectId);
      return;
    case 'evaluators':
      await prepareEvaluatorLibrary(queryClient, route, projectId);
      return;
    case 'datasets':
      await prepareDatasets(queryClient, route, projectId);
      return;
    case 'evaluator-detail':
      await prepareEvaluatorDetail(
        queryClient,
        projectId,
        route.evaluatorCode ?? '',
      );
      return;
    case 'audits':
    case 'run':
      await prepareAudits(queryClient, route, projectId, projects);
      return;
    case 'triage':
      return;
    case 'overview':
      await prepareOverview(queryClient, route, projectId);
      return;
    case 'operations':
      await prepareOperations(queryClient, route, projectId);
      return;
    case 'calendar':
      await prepareCalendar(queryClient, route, projectId);
      return;
    case 'matrix':
    case 'related-issues':
    case 'transitions':
      return;
  }
};

export const preparePushQualityNavigation = async (
  queryClient: QueryClient,
  request: NavigationPreparationRequest,
): Promise<void> => {
  const route = matchPushQualityPreparedRoute(request.target);
  if (!route) return;
  if (route.pathname === request.fromPathname
    && route.search === request.fromSearch) return;
  await Promise.all([
    loadRouteModuleWithRecovery(
      () => warmRouteModule(route),
      request.target,
    ).catch(() => undefined),
    prepareRouteData(queryClient, route),
  ]);
};
