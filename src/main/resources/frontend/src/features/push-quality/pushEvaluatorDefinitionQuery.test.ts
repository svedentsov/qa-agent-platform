import { QueryObserver } from '@tanstack/react-query';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { UserProfile } from '../../state/useUserStore';
import { pushEvaluatorDefinitionQuery } from './pushEvaluatorDefinitionQuery';
import { createPushQualityTestClient } from './pushQualityTestHarness';

const mocks = vi.hoisted(() => ({ global: vi.fn(), project: vi.fn() }));
vi.mock('./pushGlobalEvaluatorApi', () => ({
  getGlobalPushEvaluator: mocks.global,
  getProjectPushEvaluatorDefinition: mocks.project,
}));
const reader: UserProfile = {
  id: 'reader', name: 'Reader', initials: 'R', email: 'reader@example.invalid',
  roles: ['USER'], permissions: ['PUSH_QUALITY_PROFILE_READ'], authorizationStamp: 'v1',
};
const admin: UserProfile = { ...reader, roles: ['ADMIN'], permissions: ['PUSH_QUALITY_PROMPT_EDIT'] };
const envelope = (label: string) => ({ resource: { definition: { label }, versions: [] }, etag: 'etag' });

describe('pushEvaluatorDefinitionQuery identity boundaries', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mocks.global.mockResolvedValue(envelope('ADMIN'));
    mocks.project.mockResolvedValue(envelope('project-a'));
  });

  it.each([
    ['project', reader, 'project-b', 'CHECK_A'],
    ['principal', { ...reader, id: 'other-reader' }, 'project-a', 'CHECK_A'],
    ['authorization stamp', { ...reader, authorizationStamp: 'v2' }, 'project-a', 'CHECK_A'],
    ['evaluator', reader, 'project-a', 'CHECK_B'],
  ] as const)('does not show previous definition across %s while the next request is pending', async (_name, user, projectId, code) => {
    const client = createPushQualityTestClient();
    const before = pushEvaluatorDefinitionQuery(reader, 'project-a', 'CHECK_A');
    await client.ensureQueryData(before);
    const observer = new QueryObserver(client, before);
    const unsubscribe = observer.subscribe(() => undefined);
    expect(observer.getCurrentResult().data?.resource.definition.label).toBe('project-a');
    mocks.project.mockReturnValue(new Promise(() => undefined));

    observer.setOptions(pushEvaluatorDefinitionQuery(user, projectId, code));

    expect(observer.getCurrentResult().data).toBeUndefined();
    expect(observer.getCurrentResult().isPlaceholderData).toBe(false);
    unsubscribe();
    client.clear();
  });

  it('does not show the admin definition during a project-reader request', async () => {
    const client = createPushQualityTestClient();
    const before = pushEvaluatorDefinitionQuery(admin, 'project-a', 'CHECK_A');
    await client.ensureQueryData(before);
    const observer = new QueryObserver(client, before);
    const unsubscribe = observer.subscribe(() => undefined);
    expect(observer.getCurrentResult().data?.resource.definition.label).toBe('ADMIN');
    mocks.project.mockReturnValue(new Promise(() => undefined));

    observer.setOptions(pushEvaluatorDefinitionQuery(reader, 'project-a', 'CHECK_A'));

    expect(observer.getCurrentResult().data).toBeUndefined();
    expect(observer.getCurrentResult().isPlaceholderData).toBe(false);
    expect(mocks.project).toHaveBeenCalledWith('project-a', 'CHECK_A');
    unsubscribe();
    client.clear();
  });

  it('hides the previous definition when the caller disables a missing-project query', async () => {
    const client = createPushQualityTestClient();
    const before = pushEvaluatorDefinitionQuery(reader, 'project-a', 'CHECK_A');
    await client.ensureQueryData(before);
    const observer = new QueryObserver(client, before);
    const unsubscribe = observer.subscribe(() => undefined);

    observer.setOptions({ ...pushEvaluatorDefinitionQuery(reader, '', 'CHECK_A'), enabled: false });

    expect(observer.getCurrentResult().data).toBeUndefined();
    expect(observer.getCurrentResult().isPlaceholderData).toBe(false);
    expect(mocks.project).toHaveBeenCalledTimes(1);
    unsubscribe();
    client.clear();
  });
});
