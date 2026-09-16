import { QueryClient, QueryObserver } from '@tanstack/react-query';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { UserProfile } from '../../state/useUserStore';
import { pushEvaluatorCatalogQuery } from './pushEvaluatorCatalogQuery';
import { createPushQualityTestClient } from './pushQualityTestHarness';

const mocks = vi.hoisted(() => ({ global: vi.fn(), project: vi.fn() }));
vi.mock('./pushGlobalEvaluatorApi', () => ({
  listGlobalPushEvaluators: mocks.global,
  listProjectPushEvaluatorDefinitions: mocks.project,
}));

const reader: UserProfile = {
  id: 'reader', name: 'Reader', initials: 'R', email: 'reader@example.invalid',
  roles: ['USER'], permissions: ['PUSH_QUALITY_PROFILE_READ'], authorizationStamp: 'v1',
};
const admin: UserProfile = { ...reader, roles: ['ADMIN'], permissions: ['PUSH_QUALITY_PROMPT_EDIT'] };

describe('pushEvaluatorCatalogQuery', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mocks.global.mockResolvedValue({ evaluators: [{ evaluatorCode: 'ADMIN' }] });
    mocks.project.mockImplementation((projectId: string) => Promise.resolve({ evaluators: [{ evaluatorCode: projectId }] }));
  });

  it('selects project read for readers, including role or permission alone', async () => {
    for (const user of [reader, { ...admin, permissions: [] }, { ...admin, roles: ['USER'] }]) {
      await pushEvaluatorCatalogQuery(user, 'project-a').queryFn();
    }
    expect(mocks.project).toHaveBeenCalledTimes(3);
    expect(mocks.project).toHaveBeenCalledWith('project-a');
    expect(mocks.global).not.toHaveBeenCalled();
  });

  it('keeps administrative read selection when both authorities are present', async () => {
    await pushEvaluatorCatalogQuery(admin, '').queryFn();
    expect(mocks.global).toHaveBeenCalledOnce();
    expect(mocks.project).not.toHaveBeenCalled();
  });

  it('does not reuse cache across project, principal, authorization stamp or admin scope', async () => {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const first = pushEvaluatorCatalogQuery(reader, 'project-a');
    const second = pushEvaluatorCatalogQuery(reader, 'project-b');
    const nextIdentity = pushEvaluatorCatalogQuery({ ...reader, id: 'other-reader' }, 'project-a');
    const nextStamp = pushEvaluatorCatalogQuery({ ...reader, authorizationStamp: 'v2' }, 'project-a');
    const administrator = pushEvaluatorCatalogQuery(admin, 'project-a');
    for (const options of [first, second, nextIdentity, nextStamp, administrator]) {
      await client.ensureQueryData(options);
    }
    expect(mocks.project).toHaveBeenCalledTimes(4);
    expect(mocks.global).toHaveBeenCalledOnce();
    expect(client.getQueryData(first.queryKey)).toEqual({ evaluators: [{ evaluatorCode: 'project-a' }] });
    expect(client.getQueryData(second.queryKey)).toEqual({ evaluators: [{ evaluatorCode: 'project-b' }] });
    client.clear();
  });

  it('waits for a project for reader queries', () => {
    expect(pushEvaluatorCatalogQuery(reader, '').enabled).toBe(false);
    expect(pushEvaluatorCatalogQuery(admin, '').enabled).toBe(true);
  });

  it.each([
    ['project', reader, 'project-b'],
    ['principal', { ...reader, id: 'other-reader' }, 'project-a'],
    ['authorization stamp', { ...reader, authorizationStamp: 'v2' }, 'project-a'],
    ['disabled missing project', reader, ''],
  ] as const)('hides previous reader catalog across %s while the next request is pending', async (_name, user, projectId) => {
    const client = createPushQualityTestClient();
    const before = pushEvaluatorCatalogQuery(reader, 'project-a');
    await client.ensureQueryData(before);
    const observer = new QueryObserver(client, before);
    const unsubscribe = observer.subscribe(() => undefined);
    expect(observer.getCurrentResult().data?.evaluators[0].evaluatorCode).toBe('project-a');
    mocks.project.mockReturnValue(new Promise(() => undefined));

    observer.setOptions(pushEvaluatorCatalogQuery(user, projectId));

    expect(observer.getCurrentResult().data).toBeUndefined();
    expect(observer.getCurrentResult().isPlaceholderData).toBe(false);
    unsubscribe();
    client.clear();
  });

  it('hides the previous admin catalog immediately when switching to a project reader', async () => {
    const client = createPushQualityTestClient();
    const before = pushEvaluatorCatalogQuery(admin, 'project-a');
    await client.ensureQueryData(before);
    const observer = new QueryObserver(client, before);
    const unsubscribe = observer.subscribe(() => undefined);
    expect(observer.getCurrentResult().data?.evaluators[0].evaluatorCode).toBe('ADMIN');
    mocks.project.mockReturnValue(new Promise(() => undefined));

    observer.setOptions(pushEvaluatorCatalogQuery(reader, 'project-a'));

    expect(observer.getCurrentResult().data).toBeUndefined();
    expect(observer.getCurrentResult().isPlaceholderData).toBe(false);
    unsubscribe();
    client.clear();
  });
});
