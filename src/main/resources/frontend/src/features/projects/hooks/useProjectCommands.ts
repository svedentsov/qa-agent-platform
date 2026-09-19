import {useMutation, useQueryClient} from '@tanstack/react-query';
import * as projectApi from '../projectApi';
import {projectKeys} from '../projectQueryKeys';
import {pushQualityKeys} from '../../push-quality/pushQualityQueryKeys';
import type {ProjectListResponse} from '../projectTypes';

export const useProjectCommands = () => {
  const queryClient = useQueryClient();

  const invalidateCatalog = () => Promise.all([
    queryClient.invalidateQueries({queryKey: projectKeys.lists()}),
    // TMS and Issues still consume their deployed selector cache key.
    queryClient.invalidateQueries({queryKey: ['testCaseProjects']}),
    queryClient.invalidateQueries({queryKey: pushQualityKeys.projects()}),
  ]);
  const invalidateProject = (projectId: string) => Promise.all([
    queryClient.invalidateQueries({queryKey: projectKeys.detail(projectId)}),
    queryClient.invalidateQueries({queryKey: projectKeys.usage(projectId)}),
    invalidateCatalog(),
  ]);

  const updateKnownProjectRows = (project: ProjectListResponse['items'][number]) => {
    queryClient.setQueriesData<ProjectListResponse>(
      {queryKey: projectKeys.lists()},
      (current) => current
        ? {
          ...current,
          items: current.items.map((item) => item.id === project.id ? project : item),
        }
        : current,
    );
  };

  const create = useMutation({
    mutationFn: projectApi.createProject,
    onSuccess: (project) => {
      queryClient.setQueryData(projectKeys.detail(project.id), project);
      updateKnownProjectRows(project);
      void invalidateCatalog();
    },
  });

  const patch = useMutation({
    mutationFn: ({id, data}: {id: string; data: Parameters<typeof projectApi.patchProject>[1]}) => (
      projectApi.patchProject(id, data)
    ),
    onSuccess: (project) => {
      queryClient.setQueryData(projectKeys.detail(project.id), project);
      void invalidateCatalog();
      void queryClient.invalidateQueries({queryKey: projectKeys.usage(project.id)});
    },
  });

  const archive = useMutation({
    mutationFn: projectApi.archiveProject,
    onSuccess: (_result, projectId) => { void invalidateProject(projectId); },
  });

  const restore = useMutation({
    mutationFn: projectApi.restoreProject,
    onSuccess: (_result, projectId) => { void invalidateProject(projectId); },
  });

  const remove = useMutation({
    mutationFn: projectApi.deleteProject,
    onSuccess: (_result, projectId) => {
      queryClient.removeQueries({queryKey: projectKeys.detail(projectId)});
      queryClient.removeQueries({queryKey: projectKeys.usage(projectId)});
      void invalidateCatalog();
    },
  });

  return {create, patch, archive, restore, remove};
};
