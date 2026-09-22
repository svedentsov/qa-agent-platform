import { QueryClient } from '@tanstack/react-query';
import {
  beforeEach,
  describe,
  expect,
  it,
  vi,
} from 'vitest';

const mocks = vi.hoisted(() => ({
  getDataset: vi.fn(),
  getPublication: vi.fn(),
  listDatasets: vi.fn(),
  listProfiles: vi.fn(),
  listProjects: vi.fn(),
  listRevisions: vi.fn(),
  listRuns: vi.fn(),
}));

vi.mock('./api', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./api')>()),
  listPushEvaluationProfiles: mocks.listProfiles,
  listPushEvaluationProjects: mocks.listProjects,
}));

vi.mock('./pushDatasetMvpStore', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./pushDatasetMvpStore')>()),
  getPushDatasetMvp: mocks.getDataset,
  listPushDatasetRevisions: mocks.listRevisions,
  listPushDatasetTestRuns: mocks.listRuns,
  listPushDatasetsMvp: mocks.listDatasets,
}));

vi.mock('./pushEvaluatorProfileV1Api', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./pushEvaluatorProfileV1Api')>()),
  getPushEvaluatorProfileV1Publication: mocks.getPublication,
}));

vi.mock('./PushDatasetsPage', () => ({
  PushDatasetsPage: () => null,
}));

import {
  matchPushQualityPreparedRoute,
  preparePushQualityNavigation,
} from './pushQualityRoutePreparation';

describe('Push Quality dataset route preparation', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mocks.listProjects.mockResolvedValue([{ id: 'project-1', name: 'Project 1' }]);
    mocks.listDatasets.mockResolvedValue([{
      id: 'dataset-1',
      revision: 3,
      itemCount: 1,
      labeledItemCount: 1,
    }]);
    mocks.getDataset.mockResolvedValue({
      id: 'dataset-1',
      revision: 3,
      itemCount: 1,
      labeledItemCount: 1,
      items: [{ id: 'item-1' }],
    });
    mocks.listProfiles.mockResolvedValue([{
      id: 'profile-1',
      version: 2,
      defaultProfile: true,
    }]);
    mocks.listRevisions.mockResolvedValue([{ id: 'revision-1' }]);
    mocks.listRuns.mockResolvedValue([{ id: 'run-1' }]);
    mocks.getPublication.mockResolvedValue({ id: 'publication-1' });
  });

  it('warms the visible dataset workspace before committing navigation', async () => {
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    const target = '/ai-agent-testing/push-quality/datasets/dataset-1'
      + '?projectId=project-1';

    await preparePushQualityNavigation(queryClient, {
      fromPathname: '/ai-agent-testing/push-quality/audits',
      fromSearch: '?projectId=project-1',
      replace: false,
      target,
    });

    expect(mocks.getDataset).toHaveBeenCalledWith('project-1', 'dataset-1');
    expect(mocks.listDatasets).not.toHaveBeenCalled();
    expect(mocks.listRevisions).toHaveBeenCalledWith('project-1', 'dataset-1');
    expect(mocks.listRuns).toHaveBeenCalledWith('project-1', 'dataset-1');
    expect(mocks.listProfiles).toHaveBeenCalledWith('project-1');
    expect(mocks.getPublication).toHaveBeenCalledWith(
      'project-1',
      'profile-1',
      2,
    );
    expect(queryClient.getQueryData([
      'push-dataset-profile-publication',
      'project-1',
      'profile-1',
      2,
    ])).toEqual({ id: 'publication-1' });
  });

  it('does not request workspace-only data for the dataset catalog', async () => {
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });

    await preparePushQualityNavigation(queryClient, {
      fromPathname: '/ai-agent-testing/push-quality/audits',
      fromSearch: '?projectId=project-1',
      replace: false,
      target: '/ai-agent-testing/push-quality/datasets?projectId=project-1',
    });

    expect(mocks.listDatasets).toHaveBeenCalledWith('project-1');
    expect(mocks.getDataset).not.toHaveBeenCalled();
    expect(mocks.listRevisions).not.toHaveBeenCalled();
    expect(mocks.listRuns).not.toHaveBeenCalled();
    expect(mocks.listProfiles).not.toHaveBeenCalled();
  });

  it('classifies canonical catalog and workspace URLs as datasets routes', () => {
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/datasets?projectId=project-1',
    )).toEqual({
      kind: 'datasets',
      pathname: '/ai-agent-testing/push-quality/datasets',
      search: '?projectId=project-1',
    });
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/datasets/dataset-1/items/item-1?projectId=project-1',
    )).toEqual({
      kind: 'datasets',
      pathname: '/ai-agent-testing/push-quality/datasets/dataset-1/items/item-1',
      search: '?projectId=project-1',
    });
  });

  it('warms only the requested dataset for an item route', async () => {
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });

    await preparePushQualityNavigation(queryClient, {
      fromPathname: '/ai-agent-testing/push-quality/datasets',
      fromSearch: '?projectId=project-1',
      replace: false,
      target: '/ai-agent-testing/push-quality/datasets/dataset-1/items/item-1'
        + '?projectId=project-1',
    });

    expect(mocks.getDataset).toHaveBeenCalledWith('project-1', 'dataset-1');
    expect(mocks.listDatasets).not.toHaveBeenCalled();
    expect(mocks.listRevisions).not.toHaveBeenCalled();
    expect(mocks.listRuns).not.toHaveBeenCalled();
    expect(mocks.listProfiles).not.toHaveBeenCalled();
    expect(mocks.getPublication).not.toHaveBeenCalled();
  });

  it('keeps workspace cache identities isolated when the project changes', async () => {
    mocks.listProjects.mockResolvedValue([
      { id: 'project-1', name: 'Project 1' },
      { id: 'project-2', name: 'Project 2' },
    ]);
    mocks.getDataset.mockImplementation(async (
      projectId: string,
      datasetId: string,
    ) => ({
      id: datasetId,
      projectId,
    }));
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    const pathname = '/ai-agent-testing/push-quality/datasets/dataset-1';

    await preparePushQualityNavigation(queryClient, {
      fromPathname: '/ai-agent-testing/push-quality/audits',
      fromSearch: '?projectId=project-1',
      replace: false,
      target: `${pathname}?projectId=project-1`,
    });
    await preparePushQualityNavigation(queryClient, {
      fromPathname: pathname,
      fromSearch: '?projectId=project-1',
      replace: false,
      target: `${pathname}?projectId=project-2`,
    });

    expect(queryClient.getQueryData([
      'push-quality-dataset-mvp',
      'project-1',
      'dataset-1',
    ])).toEqual({
      id: 'dataset-1',
      projectId: 'project-1',
    });
    expect(queryClient.getQueryData([
      'push-quality-dataset-mvp',
      'project-2',
      'dataset-1',
    ])).toEqual({
      id: 'dataset-1',
      projectId: 'project-2',
    });
  });
});
