import { describe, expect, it } from 'vitest';
import {
  parsePushQualityTableFilterUrl,
  serializePushQualityTableFilterUrl,
} from './pushQualityTableFilterUrl';

describe('push quality table filter URL state', () => {
  it('parses a direct link into all three scoped filter states', () => {
    const result = parsePushQualityTableFilterUrl(
      'http://localhost/ai-agent-testing/push-quality/run-1'
        + '?projectId=project-1&evaluatorCode=EV-1&effectiveVerdict=BLOCK'
        + '&severity=HIGH&checksStatus=PARTIAL&checksGroup=SAFETY_ETHICS'
        + '&resultsStatus=COMPLETED&resultsStatus=FAILED'
        + '&resultsEvaluator=EV-1&resultsEvaluator=EV-2'
        + '&resultsEvaluatorMode=exclude&resultsMinScore=10&resultsMaxScore=90'
        + '#allEvaluatorResults',
    );

    expect(result.errors).toEqual([]);
    expect(result.state).toEqual({
      sourceRows: {
        evaluatorCode: 'EV-1',
        effectiveVerdict: 'BLOCK',
        severity: 'HIGH',
      },
      checks: {
        status: 'PARTIAL',
        group: 'SAFETY_ETHICS',
        evaluatorCode: null,
      },
      results: {
        statuses: ['COMPLETED', 'FAILED'],
        evaluatorCodes: ['EV-1', 'EV-2'],
        evaluatorMode: 'exclude',
        minimumScore: 10,
        maximumScore: 90,
      },
    });
  });

  it('deduplicates repeated options and omits default values', () => {
    const parsed = parsePushQualityTableFilterUrl(
      '?resultsStatus=FAILED&resultsStatus=FAILED&resultsStatus=COMPLETED'
        + '&resultsEvaluator=EV-2&resultsEvaluator=EV-2'
        + '&resultsEvaluatorMode=include',
    );

    expect(parsed.errors).toEqual([]);
    expect(parsed.state.results).toEqual({
      statuses: ['FAILED', 'COMPLETED'],
      evaluatorCodes: ['EV-2'],
      evaluatorMode: 'include',
      minimumScore: null,
      maximumScore: null,
    });

    const serialized = serializePushQualityTableFilterUrl(
      '?projectId=project-1&checksStatus=COMPLETED#checks',
      'results',
      parsed.state.results,
    );
    expect(serialized).toBe(
      '?projectId=project-1&checksStatus=COMPLETED'
        + '&resultsStatus=FAILED&resultsStatus=COMPLETED&resultsEvaluator=EV-2#checks',
    );
  });

  it('changes only the selected scope and preserves project, other params, and hash', () => {
    const sourceUrl = serializePushQualityTableFilterUrl(
      '/ai-agent-testing/push-quality/run-1'
        + '?projectId=project-1&checksGroup=STRUCTURE'
        + '&evaluatorCode=old&effectiveVerdict=BLOCK#sourceRows',
      'sourceRows',
      { evaluatorCode: 'new', severity: 'HIGH' },
    );
    expect(sourceUrl).toBe(
      '/ai-agent-testing/push-quality/run-1'
        + '?projectId=project-1&checksGroup=STRUCTURE'
        + '&evaluatorCode=new&severity=HIGH#sourceRows',
    );

    const resultsUrl = serializePushQualityTableFilterUrl(
      sourceUrl,
      'results',
      {
        statuses: ['FAILED'],
        evaluatorCodes: ['EV-1', 'EV-1'],
        evaluatorMode: 'exclude',
        minimumScore: 20,
        maximumScore: 80,
      },
    );
    expect(resultsUrl).toBe(
      '/ai-agent-testing/push-quality/run-1'
        + '?projectId=project-1&checksGroup=STRUCTURE'
        + '&evaluatorCode=new&severity=HIGH'
        + '&resultsStatus=FAILED&resultsEvaluator=EV-1'
        + '&resultsEvaluatorMode=exclude&resultsMinScore=20&resultsMaxScore=80'
        + '#sourceRows',
    );
  });

  it('reports invalid enum and range values in their own scopes', () => {
    const result = parsePushQualityTableFilterUrl(
      '?effectiveVerdict=UNKNOWN&checksGroup=UNKNOWN'
        + '&resultsStatus=UNKNOWN&resultsMinScore=90&resultsMaxScore=10',
    );

    expect(result.state.sourceRows.effectiveVerdict).toBeUndefined();
    expect(result.state.checks.group).toBeNull();
    expect(result.state.results.statuses).toEqual([]);
    expect(result.errors).toEqual(expect.arrayContaining([
      expect.objectContaining({
        scope: 'sourceRows',
        key: 'effectiveVerdict',
        code: 'INVALID_ENUM',
      }),
      expect.objectContaining({
        scope: 'checks',
        key: 'checksGroup',
        code: 'INVALID_ENUM',
      }),
      expect.objectContaining({
        scope: 'results',
        key: 'resultsStatus',
        code: 'INVALID_ENUM',
      }),
      expect.objectContaining({
        scope: 'results',
        key: 'resultsMinScore',
        code: 'INVALID_RANGE',
      }),
    ]));
  });

  it('validates every repeated scalar value and rejects conflicting duplicates', () => {
    const result = parsePushQualityTableFilterUrl(
      '?checksStatus=COMPLETED&checksStatus=PARTIAL'
        + '&evaluatorCode=EV-1&evaluatorCode=EV-2'
        + '&resultsMinScore=20&resultsMinScore=invalid'
        + '&resultsStatus=COMPLETED&resultsStatus=UNKNOWN',
    );

    expect(result.state.checks.status).toBeNull();
    expect(result.state.sourceRows.evaluatorCode).toBeUndefined();
    expect(result.state.results.minimumScore).toBe(20);
    expect(result.state.results.statuses).toEqual(['COMPLETED']);
    expect(result.errors).toEqual(expect.arrayContaining([
      expect.objectContaining({
        scope: 'sourceRows',
        key: 'evaluatorCode',
        code: 'CONFLICTING_VALUES',
      }),
      expect.objectContaining({
        scope: 'checks',
        key: 'checksStatus',
        code: 'CONFLICTING_VALUES',
      }),
      expect.objectContaining({
        scope: 'results',
        key: 'resultsMinScore',
        code: 'INVALID_RANGE',
      }),
      expect.objectContaining({
        scope: 'results',
        key: 'resultsStatus',
        code: 'INVALID_ENUM',
      }),
    ]));
  });

  it('normalizes the full 0–100 range to the inactive default', () => {
    const parsed = parsePushQualityTableFilterUrl(
      '?resultsMinScore=0&resultsMaxScore=100',
    );
    expect(parsed.errors).toEqual([]);
    expect(parsed.state.results.minimumScore).toBeNull();
    expect(parsed.state.results.maximumScore).toBeNull();

    expect(serializePushQualityTableFilterUrl(
      '?projectId=project-1&resultsMinScore=0&resultsMaxScore=100#results',
      'results',
      {
        statuses: [],
        evaluatorCodes: [],
        evaluatorMode: 'include',
        minimumScore: 0,
        maximumScore: 100,
      },
    )).toBe('?projectId=project-1#results');
  });

  it('re-parses previous and next URLs for browser back and forward restoration', () => {
    const previous = parsePushQualityTableFilterUrl(
      '?projectId=project-1&checksStatus=COMPLETED',
    );
    const nextUrl = serializePushQualityTableFilterUrl(
      '?projectId=project-1&checksStatus=COMPLETED',
      'checks',
      { status: 'PARTIAL', group: 'STRUCTURE', evaluatorCode: null },
    );
    const next = parsePushQualityTableFilterUrl(nextUrl);

    expect(previous.state.checks).toEqual({
      status: 'COMPLETED',
      group: null,
      evaluatorCode: null,
    });
    expect(next.state.checks).toEqual({
      status: 'PARTIAL',
      group: 'STRUCTURE',
      evaluatorCode: null,
    });
    expect(parsePushQualityTableFilterUrl(
      '?projectId=project-1&checksStatus=COMPLETED',
    ).state.checks).toEqual(previous.state.checks);
  });

  it('serializes a single checks filter while the other nullable fields are unset', () => {
    const withStatus = serializePushQualityTableFilterUrl(
      '?projectId=project-1#checks',
      'checks',
      { status: 'PARTIAL', group: null, evaluatorCode: null },
    );
    expect(withStatus).toBe('?projectId=project-1&checksStatus=PARTIAL#checks');

    const cleared = serializePushQualityTableFilterUrl(
      withStatus,
      'checks',
      { status: null, group: null, evaluatorCode: null },
    );
    expect(cleared).toBe('?projectId=project-1#checks');
  });
});
