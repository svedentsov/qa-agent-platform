import {keepPreviousData, useQuery} from '@tanstack/react-query';
import * as projectApi from '../projectApi';
import {projectKeys} from '../projectQueryKeys';
import type {ProjectFilters} from '../projectTypes';

export const useProjectList = (filters: ProjectFilters) => useQuery({
  queryKey: projectKeys.list(filters),
  queryFn: () => projectApi.getProjects(filters),
  placeholderData: keepPreviousData,
  staleTime: 15_000,
});

export const useProjectDetail = (projectId: string | null) => useQuery({
  queryKey: projectId ? projectKeys.detail(projectId) : projectKeys.detail('missing'),
  queryFn: () => projectApi.getProject(projectId as string),
  enabled: Boolean(projectId),
  staleTime: 15_000,
});

export const useProjectUsage = (projectId: string | null) => useQuery({
  queryKey: projectId ? projectKeys.usage(projectId) : projectKeys.usage('missing'),
  queryFn: () => projectApi.getProjectUsage(projectId as string),
  enabled: false,
  staleTime: 0,
});
