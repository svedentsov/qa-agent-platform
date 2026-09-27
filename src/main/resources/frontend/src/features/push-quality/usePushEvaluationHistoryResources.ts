import { useQueries, useQuery } from '@tanstack/react-query';
import { useEffect, useMemo, useState } from 'react';
import {
  getPushEvaluationStatus,
  getTokenCosts,
  listPushEvaluationHistory,
  listPushEvaluationHistoryAcrossProjects,
} from './api';
import {
  pushIdentityQuery,
  pushQualityKeys,
} from './pushQualityQueryKeys';
import { PUSH_QUALITY_PAGE_LIMITS } from './pushQualityApiContract.generated';
import type { PushProjectOption } from './types';

const DEFAULT_PAGE_SIZE = PUSH_QUALITY_PAGE_LIMITS.history.uiDefault;
const HISTORY_ACTIVE_RUN_REFRESH_MILLIS = 5_000;

type Options = {
  projectId: string;
  allProjects: boolean;
  projects: readonly PushProjectOption[];
  projectsLoading: boolean;
};

export const usePushEvaluationHistoryResources = ({
  projectId,
  allProjects,
  projects,
  projectsLoading,
}: Options) => {
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState<number>(DEFAULT_PAGE_SIZE);

  useEffect(() => {
    setPage(0);
  }, [allProjects, projectId]);

  const projectSignature = useMemo(
    () => [...projects]
      .sort((left, right) => left.id.localeCompare(right.id))
      .map(project => `${project.id}:${project.name}`)
      .join('|'),
    [projects],
  );
  const historyEnabled = allProjects
    ? !projectsLoading
    : Boolean(projectId);

  const historyQuery = useQuery({
    queryKey: allProjects
      ? pushQualityKeys.systemHistory(projectSignature, page, pageSize)
      : pushQualityKeys.history(projectId, page, pageSize),
    queryFn: () => allProjects
      ? listPushEvaluationHistoryAcrossProjects(projects, page, pageSize)
      : listPushEvaluationHistory(projectId, page, pageSize),
    enabled: historyEnabled,
    ...pushIdentityQuery,
  });
  const tokenCostsQuery = useQuery({
    queryKey: ['token-costs'],
    queryFn: getTokenCosts,
    enabled: historyEnabled,
    staleTime: 5 * 60 * 1000,
  });
  const history = historyQuery.data;
  const activeHistoryItems = useMemo(
    () => (history?.items ?? []).filter(item => item.status === 'EVALUATING'),
    [history?.items],
  );
  const activeHistoryRunQueries = useQueries({
    queries: activeHistoryItems.map(item => ({
      queryKey: pushQualityKeys.run(item.runId),
      queryFn: () => getPushEvaluationStatus(item.runId),
      refetchInterval: HISTORY_ACTIVE_RUN_REFRESH_MILLIS,
      ...pushIdentityQuery,
    })),
  });
  const activeHistoryRunsById = useMemo(() => new Map(
    activeHistoryItems.flatMap((item, index) => {
      const run = activeHistoryRunQueries[index]?.data;
      return run ? [[item.runId, run] as const] : [];
    }),
  ), [activeHistoryItems, activeHistoryRunQueries]);

  return {
    page,
    setPage,
    pageSize,
    setPageSize,
    historyEnabled,
    historyQuery,
    history,
    tokenCostsQuery,
    activeHistoryRunsById,
  };
};

export type PushEvaluationHistoryResources = ReturnType<
  typeof usePushEvaluationHistoryResources
>;
