import type { QueryClient, QueryKey } from '@tanstack/react-query';
import type { AttemptExchangeContext } from './pushEvaluatorAttemptExchangeApi';
import type { PushRowFilters } from './types';
import type {
  PushProblemAssociationFilters,
  PushQualityCalendarFilters,
} from './api';
import type {
  PushEvaluatorExecutionFilters,
  PushEvaluatorFilters,
} from './pushEvaluatorApi';

/**
 * Push Quality resource identities are intentionally centralized. Factories
 * retain the deployed cache-key wire shape while preventing aliases such as
 * `push-quality-run-status` from creating a second cache entry for one run.
 */
export const pushQualityKeys = {
  projects: () => ['push-quality-projects'] as const,
  profiles: (projectId: string) => (
    ['push-quality-profiles', projectId] as const
  ),
  rescoreProfiles: (projectId: string) => (
    ['push-quality-rescore-profiles', projectId] as const
  ),
  referenceSnapshots: (projectId: string) => (
    ['push-quality-reference-snapshots', projectId] as const
  ),
  referenceSnapshot: (projectId: string, snapshotId: string) => (
    ['push-quality-reference-snapshot', projectId, snapshotId] as const
  ),
  datasets: (projectId: string) => (
    ['push-quality-datasets-mvp', projectId] as const
  ),
  dataset: (projectId: string, datasetId: string) => (
    ['push-quality-dataset-mvp', projectId, datasetId] as const
  ),
  datasetItems: (projectId: string, datasetId: string) => (
    ['push-quality-dataset-items-mvp', projectId, datasetId] as const
  ),
  datasetItem: (
    projectId: string,
    datasetId: string,
    itemId: string,
  ) => (
    ['push-quality-dataset-item-mvp', projectId, datasetId, itemId] as const
  ),
  evaluatorCatalog: (
    projectId: string,
    filters: PushEvaluatorFilters,
  ) => ['push-evaluator-catalog', projectId, filters] as const,
  evaluatorDetail: (
    projectId: string,
    evaluatorCode: string,
    policyVersion = 'current',
  ) => (
    [
      'push-evaluator-detail',
      projectId,
      evaluatorCode,
      policyVersion,
    ] as const
  ),
  evaluatorUsage: (projectId: string, evaluatorCode: string) => (
    ['push-evaluator-usage', projectId, evaluatorCode] as const
  ),
  evaluatorCapabilities: (projectId: string) => (
    ['push-evaluator-capabilities', projectId] as const
  ),
  evaluatorExecutions: (
    projectId: string,
    evaluatorCode: string,
    filters: PushEvaluatorExecutionFilters,
  ) => (
    ['push-evaluator-executions', projectId, evaluatorCode, filters] as const
  ),
  evaluatorExecution: (
    projectId: string,
    evaluatorCode: string,
    runId: string,
  ) => (
    ['push-evaluator-execution', projectId, evaluatorCode, runId] as const
  ),
  evaluatorAttemptResult: (projectId: string, evaluatorCode: string, evaluatorVersionId: string,
    runId: string, attemptId: string, itemRef: string) => (
    ['push-evaluator-attempt-result', projectId, evaluatorCode, evaluatorVersionId, runId, attemptId, itemRef] as const
  ),
  evaluatorAttemptExchange: (context: AttemptExchangeContext, authScope: readonly string[]) => (
    ['push-evaluator-attempt-exchange', context.source, context.projectId, context.evaluatorCode, context.evaluatorVersionId,
      context.runId, context.attemptId, context.subject.itemRef, context.subject.rowEvaluationId,
      context.subject.rowId, context.subject.rowNumber, context.taskType, context.subjectCount, authScope] as const
  ),
  run: (runId: string | undefined) => (
    ['push-quality-run', runId] as const
  ),
  draftPreview: (runId: string | undefined) => (
    ['push-quality-draft-preview', runId] as const
  ),
  scoreExplanation: (runId: string) => (
    ['push-quality-score-explanation', runId] as const
  ),
  historyRoot: (projectId: string) => (
    ['push-quality-history', projectId] as const
  ),
  history: (projectId: string, page: number, pageSize: number) => (
    ['push-quality-history', projectId, page, pageSize] as const
  ),
  systemHistoryRoot: () => (
    ['push-quality-history', 'all'] as const
  ),
  systemHistory: (
    projectSignature: string,
    page: number,
    pageSize: number,
  ) => (
    [
      'push-quality-history',
      'all',
      projectSignature,
      page,
      pageSize,
    ] as const
  ),
  dashboardRoot: (runId: string) => (
    ['push-quality-dashboard', runId] as const
  ),
  dashboard: (runId: string, filters: PushRowFilters) => (
    ['push-quality-dashboard', runId, filters] as const
  ),
  trendsRoot: (projectId: string) => (
    ['push-quality-trends', projectId] as const
  ),
  trends: (
    projectId: string,
    metricKey: string,
    from: string,
    to: string,
    runId?: string,
  ) => [
    'push-quality-trends',
    projectId,
    metricKey,
    from,
    to,
    runId ?? 'unversioned',
  ] as const,
  calendarRoot: (projectId: string) => (
    ['push-quality-calendar', projectId] as const
  ),
  calendar: (
    projectId: string,
    filters: PushQualityCalendarFilters,
  ) => (
    ['push-quality-calendar', projectId, filters] as const
  ),
  operationalDashboardRoot: (projectId: string) => (
    ['push-quality-operational-dashboard', projectId] as const
  ),
  operationalDashboard: (
    projectId: string,
    from: string,
    to: string,
  ) => ['push-quality-operational-dashboard', projectId, from, to] as const,
  rowsRoot: (runId: string) => ['push-quality-rows', runId] as const,
  rows: (
    runId: string,
    filters: PushRowFilters,
    page: number,
    pageSize: number,
    snapshotToken: string | null,
  ) => [
    'push-quality-rows',
    runId,
    filters,
    page,
    pageSize,
    snapshotToken,
  ] as const,
  sourceRowsRoot: (runId: string) => (
    ['push-quality-source-rows', runId] as const
  ),
  sourceRows: (
    runId: string,
    page: number,
    pageSize: number,
    snapshotToken: string | null,
    live: boolean,
  ) => [
    'push-quality-source-rows',
    runId,
    page,
    pageSize,
    snapshotToken,
    live,
  ] as const,
  evaluatorResultsSummary: (runId: string) => (
    ['push-quality-evaluator-results-summary', runId] as const
  ),
  evaluatorRerun: (runId: string, operationId: string) => (
    ['push-quality-evaluator-rerun', runId, operationId] as const
  ),
  evaluatorRowsRoot: (runId: string) => (
    ['push-quality-evaluator-rows', runId] as const
  ),
  evaluatorRows: (
    runId: string,
    evaluatorCode: string,
    page: number,
    size: number,
  ) => (
    ['push-quality-evaluator-rows', runId, evaluatorCode, page, size] as const
  ),
  triageMatrix: (
    runId: string,
    page: number,
    size: number,
    evaluatorCodes: readonly string[],
  ) => (
    [
      'push-quality-triage-matrix',
      runId,
      page,
      size,
      evaluatorCodes,
    ] as const
  ),
  problemAssociationsRoot: (projectId: string) => (
    ['push-quality-problem-associations', projectId] as const
  ),
  problemAssociations: (
    projectId: string,
    filters: PushProblemAssociationFilters,
  ) => (
    ['push-quality-problem-associations', projectId, filters] as const
  ),
  problemAssociationOccurrences: (
    projectId: string,
    snapshotToken: string,
    leftEvaluatorCode: string,
    rightEvaluatorCode: string,
    page: number,
    size: number,
  ) => (
    [
      'push-quality-problem-association-occurrences',
      projectId,
      snapshotToken,
      leftEvaluatorCode,
      rightEvaluatorCode,
      page,
      size,
    ] as const
  ),
  allEvaluatorRows: (
    runId: string,
    filters: Record<string, string | readonly string[] | undefined>,
    page: number,
    size: number,
    sort: string,
    descending: boolean,
    sortOrders: readonly string[] = [],
  ) => (
    [
      'push-quality-all-evaluator-rows',
      runId,
      filters,
      page,
      size,
      sort,
      descending,
      sortOrders,
    ] as const
  ),
  rowRoot: (runId: string, rowId: string) => (
    ['push-quality-row', runId, rowId] as const
  ),
  row: (
    runId: string,
    rowId: string,
    rowEvaluationId?: string | null,
  ) => [
    'push-quality-row',
    runId,
    rowId,
    rowEvaluationId ?? 'latest',
  ] as const,
  semanticExchange: (
    runId: string,
    rowId: string,
    rowEvaluationId: string,
    stageAttemptId: string,
  ) => [
    'push-quality-semantic-exchange',
    runId,
    rowId,
    rowEvaluationId,
    stageAttemptId,
  ] as const,
  correctedExport: (runId: string, exportId?: string) => (
    ['push-quality-corrected-export', runId, exportId] as const
  ),
  compareRoot: (projectId: string) => (
    ['push-quality-compare', projectId] as const
  ),
  compare: (
    projectId: string,
    baselineRunId?: string,
    candidateRunId?: string,
  ) => [
    'push-quality-compare',
    projectId,
    baselineRunId,
    candidateRunId,
  ] as const,
  personalizationContexts: (projectId: string) => (
    ['push-personalization-contexts', projectId] as const
  ),
  personalizationActions: (projectId: string) => (
    ['push-personalization-actions', projectId] as const
  ),
  personalizationExperiments: (projectId: string) => (
    ['push-personalization-experiments', projectId] as const
  ),
  personalizationExperiment: (
    projectId: string,
    experimentId: string,
  ) => ['push-personalization-experiment', projectId, experimentId] as const,
  banditReadiness: (projectId: string, experimentId: string) => (
    ['push-bandit-readiness', projectId, experimentId] as const
  ),
  shuffleTest: (projectId: string, experimentId: string) => (
    ['push-shuffle-test', projectId, experimentId] as const
  ),
  incrementalLiftRoot: (projectId: string, experimentId: string) => (
    ['push-incremental-lift', projectId, experimentId] as const
  ),
  incrementalLift: (
    projectId: string,
    experimentId: string,
    outcomeType?: string,
  ) => [
    'push-incremental-lift',
    projectId,
    experimentId,
    outcomeType,
  ] as const,
};

/** Explicitly overrides the application-wide cross-key previous-data policy. */
export const pushIdentityQuery = {
  placeholderData: undefined,
  // Push audit screens must remain usable with the last successfully loaded
  // project-scoped snapshot when the backend becomes temporarily unavailable.
  // Query keys still isolate projects and resources, so no cross-key data is
  // shown while the in-memory cache survives navigation for the app session.
  gcTime: Infinity,
} as const;

export type PushQualityMutationEvent =
  | {
    type: 'RUN_SNAPSHOT_APPLIED';
    projectId: string;
    runId: string;
  }
  | {
    type: 'ROW_REVIEWED';
    projectId: string;
    runId: string;
    rowId: string;
  }
  | {
    type: 'ROW_CHANGED';
    projectId: string;
    runId: string;
    rowId: string;
  }
  | {
    type: 'HISTORY_CHANGED';
    projectId: string;
  }
  | {
    type: 'REFERENCE_PUBLISHED';
    projectId: string;
    snapshotId: string;
  }
  | {
    type: 'PERSONALIZATION_CONTEXT_PUBLISHED';
    projectId: string;
  }
  | {
    type: 'PERSONALIZATION_ACTION_REGISTERED';
    projectId: string;
  }
  | {
    type: 'PERSONALIZATION_EXPERIMENT_PUBLISHED';
    projectId: string;
    experimentId: string;
  }
  | {
    type: 'PERSONALIZATION_OUTCOME_RECORDED';
    projectId: string;
    experimentId: string;
  };

export const pushQualityMutationInvalidations = (
  event: PushQualityMutationEvent,
): readonly QueryKey[] => {
  switch (event.type) {
    case 'RUN_SNAPSHOT_APPLIED':
      return [
        pushQualityKeys.historyRoot(event.projectId),
        pushQualityKeys.systemHistoryRoot(),
        pushQualityKeys.dashboardRoot(event.runId),
        pushQualityKeys.rowsRoot(event.runId),
        pushQualityKeys.sourceRowsRoot(event.runId),
        pushQualityKeys.operationalDashboardRoot(event.projectId),
        pushQualityKeys.trendsRoot(event.projectId),
        pushQualityKeys.compareRoot(event.projectId),
        pushQualityKeys.calendarRoot(event.projectId),
        pushQualityKeys.problemAssociationsRoot(event.projectId),
      ];
    case 'ROW_REVIEWED':
    case 'ROW_CHANGED':
      return [
        pushQualityKeys.rowRoot(event.runId, event.rowId),
        pushQualityKeys.run(event.runId),
        pushQualityKeys.historyRoot(event.projectId),
        pushQualityKeys.systemHistoryRoot(),
        pushQualityKeys.dashboardRoot(event.runId),
        pushQualityKeys.rowsRoot(event.runId),
        pushQualityKeys.sourceRowsRoot(event.runId),
        pushQualityKeys.operationalDashboardRoot(event.projectId),
        pushQualityKeys.trendsRoot(event.projectId),
        pushQualityKeys.compareRoot(event.projectId),
        pushQualityKeys.calendarRoot(event.projectId),
        pushQualityKeys.problemAssociationsRoot(event.projectId),
      ];
    case 'HISTORY_CHANGED':
      return [
        pushQualityKeys.historyRoot(event.projectId),
        pushQualityKeys.systemHistoryRoot(),
        pushQualityKeys.operationalDashboardRoot(event.projectId),
        pushQualityKeys.trendsRoot(event.projectId),
        pushQualityKeys.compareRoot(event.projectId),
        pushQualityKeys.calendarRoot(event.projectId),
        pushQualityKeys.problemAssociationsRoot(event.projectId),
      ];
    case 'REFERENCE_PUBLISHED':
      return [
        pushQualityKeys.referenceSnapshots(event.projectId),
        pushQualityKeys.referenceSnapshot(
          event.projectId,
          event.snapshotId,
        ),
      ];
    case 'PERSONALIZATION_CONTEXT_PUBLISHED':
      return [pushQualityKeys.personalizationContexts(event.projectId)];
    case 'PERSONALIZATION_ACTION_REGISTERED':
      return [pushQualityKeys.personalizationActions(event.projectId)];
    case 'PERSONALIZATION_EXPERIMENT_PUBLISHED':
      return [
        pushQualityKeys.personalizationExperiments(event.projectId),
        pushQualityKeys.personalizationExperiment(
          event.projectId,
          event.experimentId,
        ),
        pushQualityKeys.banditReadiness(
          event.projectId,
          event.experimentId,
        ),
        pushQualityKeys.shuffleTest(event.projectId, event.experimentId),
        pushQualityKeys.incrementalLiftRoot(
          event.projectId,
          event.experimentId,
        ),
      ];
    case 'PERSONALIZATION_OUTCOME_RECORDED':
      return [
        pushQualityKeys.banditReadiness(
          event.projectId,
          event.experimentId,
        ),
        pushQualityKeys.incrementalLiftRoot(
          event.projectId,
          event.experimentId,
        ),
      ];
  }
};

export const invalidatePushQualityMutation = async (
  queryClient: QueryClient,
  event: PushQualityMutationEvent,
): Promise<void> => {
  await Promise.all(
    pushQualityMutationInvalidations(event).map((queryKey) => (
      queryClient.invalidateQueries({ queryKey })
    )),
  );
};

export type PushQualityProject = { id: string };

export const resolvePushQualityProjectId = (
  requestedProjectId: string,
  currentProjectId: string,
  storedProjectId: string | null,
  projects: readonly PushQualityProject[],
): string => {
  const projectIds = new Set(projects.map((project) => project.id));
  return [requestedProjectId, currentProjectId, storedProjectId ?? '']
    .find((candidate) => candidate && projectIds.has(candidate))
    ?? projects[0]?.id
    ?? '';
};
