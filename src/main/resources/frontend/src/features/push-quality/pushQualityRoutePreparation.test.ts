import { beforeEach, describe, expect, it } from 'vitest';
import {
  clearPreparedPushQualityWindowsForTests,
  getPreparedPushQualityWindowTo,
  reservePreparedPushQualityWindowTo,
} from './pushQualityNavigationPreparation';
import { matchPushQualityPreparedRoute } from './pushQualityRoutes';

describe('pushQualityRoutePreparation', () => {
  beforeEach(() => clearPreparedPushQualityWindowsForTests());

  it('classifies every route shape that can replace Push Quality content', () => {
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality?projectId=p1',
    )).toMatchObject({ kind: 'overview' });
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/control-room?projectId=p1&windowDays=90',
    )).toMatchObject({ kind: 'control-room' });
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/investigation?projectId=p1&windowDays=90',
    )).toMatchObject({ kind: 'investigation' });
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/calendar?projectId=p1&windowDays=90',
    )).toMatchObject({ kind: 'calendar' });
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/regressions?projectId=p1&baseline=a&candidate=b',
    )).toMatchObject({ kind: 'regressions' });
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/efficiency?projectId=p1&windowDays=90',
    )).toMatchObject({ kind: 'efficiency' });
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/stability?projectId=p1&windowDays=90',
    )).toMatchObject({ kind: 'stability' });
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/transitions?projectId=p1&baseline=a&candidate=b',
    )).toMatchObject({ kind: 'transitions' });
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/health?projectId=p1&windowDays=30',
    )).toMatchObject({ kind: 'health' });
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/coverage?projectId=p1&runId=run-1',
    )).toMatchObject({ kind: 'coverage' });
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/check-matrix?projectId=p1&windowDays=90',
    )).toMatchObject({ kind: 'matrix' });
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/related-issues?projectId=p1&windowDays=90',
    )).toMatchObject({ kind: 'related-issues' });
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/evaluators/TOV_TITLE_LENGTH?projectId=p1',
    )).toMatchObject({
      kind: 'evaluator-detail',
      evaluatorCode: 'TOV_TITLE_LENGTH',
    });
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/profiles/family-1?projectId=p1&draftId=draft-1',
    )).toMatchObject({
      kind: 'profiles',
      familyId: 'family-1',
      profileDraftId: 'draft-1',
    });
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/profiles/family-1?projectId=p1&version=12',
    )).toMatchObject({
      kind: 'profiles',
      familyId: 'family-1',
      profileVersion: 12,
    });
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/profiles/family-1?projectId=p1&projectId=p2&version=12',
    )).toBeNull();
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/profiles/family-1?projectId=&version=12',
    )).toBeNull();
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/profiles/family-1?version=12',
    )).toBeNull();
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/profiles/drafts/draft-1?projectId=p1',
    )).toBeNull();
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/profiles/family-1/versions/12?projectId=p1',
    )).toBeNull();
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/profiles/family-1?projectId=p1&draftId=draft-1&version=12',
    )).toBeNull();
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/profiles/family-1?projectId=p1&version=0',
    )).toBeNull();
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/datasets/set-1/items/item-1?projectId=p1',
    )).toMatchObject({ kind: 'datasets' });
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/run-1/rows/row-1/next/evaluations/eval-1',
    )).toMatchObject({
      kind: 'row-next',
      runId: 'run-1',
      rowId: 'row-1',
      rowEvaluationId: 'eval-1',
    });
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/run-1/rows/row-1',
    )).toBeNull();
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/run-1',
    )).toMatchObject({ kind: 'run', runId: 'run-1' });
    expect(matchPushQualityPreparedRoute('/agentops/observability')).toBeNull();
  });

  it('shares one exact time boundary between prefetch and first render', () => {
    const pathname = '/ai-agent-testing/push-quality';
    const search = '?projectId=p1&windowDays=7';
    const reserved = '2026-08-15T10:11:12.345Z';

    reservePreparedPushQualityWindowTo(
      'overview',
      pathname,
      search,
      reserved,
      { hash: '' },
    );

    expect(getPreparedPushQualityWindowTo(
      'overview',
      pathname,
      search,
      { hash: '' },
    )).toBe(reserved);
    expect(getPreparedPushQualityWindowTo(
      'operations',
      pathname,
      search,
      { hash: '' },
    )).not.toBe(reserved);
  });

  it('isolates reserved time by browser window and exact route target', () => {
    const firstWindow = {};
    const secondWindow = {};
    const pathname = '/ai-agent-testing/push-quality/overview';
    const search = '?projectId=project-a';
    const hash = '#summary';
    const reserved = '2026-08-15T10:11:12.345Z';

    reservePreparedPushQualityWindowTo(
      'overview',
      pathname,
      search,
      reserved,
      { window: firstWindow, hash },
    );

    expect(getPreparedPushQualityWindowTo(
      'overview', pathname, search, { window: firstWindow, hash },
    )).toBe(reserved);
    expect(getPreparedPushQualityWindowTo(
      'overview', pathname, search, { window: firstWindow, hash: '#history' },
    )).not.toBe(reserved);
    expect(getPreparedPushQualityWindowTo(
      'overview', pathname, search, { window: secondWindow, hash },
    )).not.toBe(reserved);
  });
});
