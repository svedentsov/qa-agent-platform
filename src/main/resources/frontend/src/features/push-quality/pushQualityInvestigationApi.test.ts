import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  getPushQualityInvestigation,
  getPushQualityInvestigationAffectedRows,
  PushQualityInvestigationApiError,
} from './pushQualityInvestigationApi';

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('pushQualityInvestigationApi', () => {
  it('encodes the main snapshot filters and omits baseline id outside explicit mode', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify({ runs: [] }), {
      status: 200,
      headers: { 'Content-Type': 'application/json' },
    }));
    vi.stubGlobal('fetch', fetchMock);

    await getPushQualityInvestigation('project / 1', {
      windowDays: 90,
      runScope: 'batch',
      candidateRunId: 'run-2',
      baselineMode: 'previous-compatible',
      baselineRunId: 'must-not-leak',
      hierarchy: 'macro',
      metric: 'delta',
    });

    const url = String(fetchMock.mock.calls[0][0]);
    expect(url).toContain('/projects/project%20%2F%201/push-evaluations/investigation?');
    expect(url).toContain('candidateRunId=run-2');
    expect(url).not.toContain('must-not-leak');
  });

  it('binds affected rows to selection and snapshot token', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify({ items: [] }), {
      status: 200,
      headers: { 'Content-Type': 'application/json' },
    }));
    vi.stubGlobal('fetch', fetchMock);

    await getPushQualityInvestigationAffectedRows(
      'project-1',
      'a'.repeat(64),
      'b'.repeat(64),
      2,
      25,
    );

    const url = String(fetchMock.mock.calls[0][0]);
    expect(url).toContain(`/selections/${'a'.repeat(64)}/rows?`);
    expect(url).toContain(`snapshotToken=${'b'.repeat(64)}`);
    expect(url).toContain('page=2');
  });

  it('preserves server status and code for snapshot recovery', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({
      code: 'SNAPSHOT_EXPIRED',
      message: 'expired',
    }), {
      status: 410,
      headers: { 'Content-Type': 'application/json' },
    })));

    await expect(getPushQualityInvestigationAffectedRows(
      'project-1',
      'a'.repeat(64),
      'b'.repeat(64),
      0,
    )).rejects.toMatchObject<Partial<PushQualityInvestigationApiError>>({
      status: 410,
      code: 'SNAPSHOT_EXPIRED',
    });
  });
});
