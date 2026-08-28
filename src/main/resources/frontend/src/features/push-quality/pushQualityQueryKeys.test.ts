import { QueryClient } from '@tanstack/react-query';
import { describe, expect, it, vi } from 'vitest';
import {
  invalidatePushQualityMutation,
  pushIdentityQuery,
  pushQualityKeys,
  pushQualityMutationInvalidations,
  resolvePushQualityProjectId,
} from './pushQualityQueryKeys';

const projectId = '10000000-0000-0000-0000-000000000001';
const runId = '20000000-0000-0000-0000-000000000001';
const rowId = '30000000-0000-0000-0000-000000000001';

describe('pushQualityQueryKeys', () => {
  it('uses one canonical run and revision-bound row identity', () => {
    expect(pushQualityKeys.run(runId)).toEqual([
      'push-quality-run',
      runId,
    ]);
    expect(pushQualityKeys.row(runId, rowId)).toEqual([
      'push-quality-row',
      runId,
      rowId,
      'latest',
    ]);
    expect(pushQualityKeys.row(runId, rowId, 'revision-2')).toEqual([
      'push-quality-row',
      runId,
      rowId,
      'revision-2',
    ]);
    expect(pushQualityKeys.calendar(projectId, {
      windowDays: 90,
      timeZone: 'Europe/Moscow',
      runScope: 'batch',
      metric: 'overall-score',
    })).toEqual([
      'push-quality-calendar',
      projectId,
      {
        windowDays: 90,
        timeZone: 'Europe/Moscow',
        runScope: 'batch',
        metric: 'overall-score',
      },
    ]);
    expect(pushIdentityQuery).toEqual({
      placeholderData: undefined,
      gcTime: Infinity,
    });
  });

  it('invalidates every stale namespace after a row review', () => {
    expect(pushQualityMutationInvalidations({
      type: 'ROW_REVIEWED',
      projectId,
      runId,
      rowId,
    })).toEqual([
      ['push-quality-row', runId, rowId],
      ['push-quality-run', runId],
      ['push-quality-history', projectId],
      ['push-quality-history', 'all'],
      ['push-quality-dashboard', runId],
      ['push-quality-rows', runId],
      ['push-quality-source-rows', runId],
      ['push-quality-operational-dashboard', projectId],
      ['push-quality-trends', projectId],
      ['push-quality-compare', projectId],
      ['push-quality-calendar', projectId],
      ['push-quality-problem-associations', projectId],
    ]);
  });

  it('keeps an authoritative mutation snapshot while refreshing dependents', () => {
    const invalidations = pushQualityMutationInvalidations({
      type: 'RUN_SNAPSHOT_APPLIED',
      projectId,
      runId,
    });
    expect(invalidations).toContainEqual([
      'push-quality-history',
      projectId,
    ]);
    expect(invalidations).not.toContainEqual([
      'push-quality-run',
      runId,
    ]);
  });

  it('executes the typed invalidation map through QueryClient', async () => {
    const client = new QueryClient();
    const invalidate = vi.spyOn(client, 'invalidateQueries')
      .mockResolvedValue();

    await invalidatePushQualityMutation(client, {
      type: 'PERSONALIZATION_OUTCOME_RECORDED',
      projectId,
      experimentId: 'experiment-1',
    });

    expect(invalidate.mock.calls).toEqual([
      [{ queryKey: ['push-bandit-readiness', projectId, 'experiment-1'] }],
      [{ queryKey: ['push-incremental-lift', projectId, 'experiment-1'] }],
    ]);
  });

  it('treats the URL project as canonical and rejects unknown identities', () => {
    const projects = [{ id: 'project-a' }, { id: 'project-b' }];
    expect(resolvePushQualityProjectId(
      'project-b',
      'project-a',
      'project-a',
      projects,
    )).toBe('project-b');
    expect(resolvePushQualityProjectId(
      'unknown',
      '',
      'project-b',
      projects,
    )).toBe('project-b');
    expect(resolvePushQualityProjectId('', '', null, [])).toBe('');
  });
});
