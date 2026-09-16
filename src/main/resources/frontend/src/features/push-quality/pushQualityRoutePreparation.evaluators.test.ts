import { QueryClient } from '@tanstack/react-query';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useUserStore, type UserProfile } from '../../state/useUserStore';
import { pushEvaluatorCatalogQuery } from './pushEvaluatorCatalogQuery';
import { preparePushQualityNavigation } from './pushQualityRoutePreparation';

const mocks = vi.hoisted(() => ({ global: vi.fn(), project: vi.fn(), projects: vi.fn() }));
vi.mock('./api', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./api')>()), listPushEvaluationProjects: mocks.projects,
}));
vi.mock('./pushGlobalEvaluatorApi', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./pushGlobalEvaluatorApi')>()),
  listGlobalPushEvaluators: mocks.global, listProjectPushEvaluatorDefinitions: mocks.project,
}));
vi.mock('./PushEvaluatorLibraryPage', () => ({ PushEvaluatorLibraryPage: () => null }));

const reader: UserProfile = {
  id: 'reader', name: 'Reader', initials: 'R', email: 'reader@example.invalid',
  roles: ['USER'], permissions: ['PUSH_QUALITY_PROFILE_READ'], authorizationStamp: 'v1',
};

describe('evaluator library route preparation', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mocks.projects.mockResolvedValue([{ id: 'project-1', name: 'Project 1' }]);
    mocks.global.mockResolvedValue({ evaluators: [] });
    mocks.project.mockResolvedValue({ evaluators: [] });
    useUserStore.getState().setAuthenticatedUser(reader);
  });
  afterEach(() => useUserStore.getState().markAnonymous());

  it('prewarms the same project-reader query as the library without a denied admin request', async () => {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    await preparePushQualityNavigation(client, {
      fromPathname: '/ai-agent-testing/push-quality/audits', fromSearch: '', replace: false,
      target: '/ai-agent-testing/push-quality/evaluators?projectId=project-1',
    });
    expect(mocks.project).toHaveBeenCalledWith('project-1');
    expect(mocks.global).not.toHaveBeenCalled();
    expect(client.getQueryData(pushEvaluatorCatalogQuery(reader, 'project-1').queryKey))
      .toEqual({ evaluators: [] });
    client.clear();
  });

  it('prewarms the admin catalog only for an authorized administrator', async () => {
    useUserStore.getState().setAuthenticatedUser({
      ...reader, roles: ['ADMIN'], permissions: ['PUSH_QUALITY_PROMPT_EDIT'],
    });
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    await preparePushQualityNavigation(client, {
      fromPathname: '/ai-agent-testing/push-quality/audits', fromSearch: '', replace: false,
      target: '/ai-agent-testing/push-quality/evaluators?projectId=project-1',
    });
    expect(mocks.global).toHaveBeenCalledOnce();
    expect(mocks.project).not.toHaveBeenCalled();
    client.clear();
  });

  it('keeps a late project A prefetch in A when navigation has moved to project B', async () => {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    mocks.projects.mockResolvedValue([
      { id: 'project-a', name: 'Project A' },
      { id: 'project-b', name: 'Project B' },
    ]);
    let releaseProjectA: (() => void) | undefined;
    const projectAGate = new Promise<void>((resolve) => {
      releaseProjectA = resolve;
    });
    mocks.project.mockImplementation(async (projectId: string) => {
      if (projectId === 'project-a') await projectAGate;
      return { evaluators: [projectId] };
    });

    const prepareProjectA = preparePushQualityNavigation(client, {
      fromPathname: '/ai-agent-testing/push-quality/audits',
      fromSearch: '?projectId=project-a',
      replace: false,
      target: '/ai-agent-testing/push-quality/evaluators?projectId=project-a',
    });
    const prepareProjectB = preparePushQualityNavigation(client, {
      fromPathname: '/ai-agent-testing/push-quality/evaluators',
      fromSearch: '?projectId=project-a',
      replace: false,
      target: '/ai-agent-testing/push-quality/evaluators?projectId=project-b',
    });
    await prepareProjectB;

    const projectAKey = pushEvaluatorCatalogQuery(reader, 'project-a').queryKey;
    const projectBKey = pushEvaluatorCatalogQuery(reader, 'project-b').queryKey;
    expect(client.getQueryData(projectBKey)).toEqual({ evaluators: ['project-b'] });
    expect(client.getQueryData(projectAKey)).toBeUndefined();

    releaseProjectA?.();
    await prepareProjectA;

    expect(client.getQueryData(projectAKey)).toEqual({ evaluators: ['project-a'] });
    expect(client.getQueryData(projectBKey)).toEqual({ evaluators: ['project-b'] });
    expect(mocks.project).toHaveBeenCalledTimes(2);
    expect(mocks.project).toHaveBeenCalledWith('project-a');
    expect(mocks.project).toHaveBeenCalledWith('project-b');
    client.clear();
  });

  it('prepares the same pathname and query when only the target hash changes', async () => {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    await preparePushQualityNavigation(client, {
      fromPathname: '/ai-agent-testing/push-quality/evaluators',
      fromSearch: '?projectId=project-1',
      replace: false,
      target: '/ai-agent-testing/push-quality/evaluators?projectId=project-1#catalog',
    });

    expect(mocks.project).toHaveBeenCalledWith('project-1');
    client.clear();
  });
});
