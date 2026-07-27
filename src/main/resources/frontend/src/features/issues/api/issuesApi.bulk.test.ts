import { afterEach, describe, expect, it, vi } from 'vitest';
import { IssueStatus } from '../types';
import { bulkUpdateAssignee, bulkUpdateStatus } from './issuesApi';

vi.mock('../../../api', () => ({
  buildIdentityHeaders: () => ({ 'X-Test-Identity': 'actor' }),
}));

describe('issuesApi bulk contracts', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('sends status and ids in one typed JSON body', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal('fetch', fetchMock);
    const ids = [
      '2f695979-5bde-4224-aa83-1aa5f6bced8e',
      '636c635b-18ae-40f2-b174-2210e0085834',
    ];

    await bulkUpdateStatus(ids, IssueStatus.IN_REVIEW);

    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toBe('/api/v1/issues/bulk/status');
    expect(new URL(url, 'http://localhost').search).toBe('');
    expect(JSON.parse(String(init.body))).toEqual({ ids, status: IssueStatus.IN_REVIEW });
  });

  it('sends nullable assignee and ids in one typed JSON body', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal('fetch', fetchMock);
    const ids = [
      '2f695979-5bde-4224-aa83-1aa5f6bced8e',
      '636c635b-18ae-40f2-b174-2210e0085834',
    ];
    const assigneeId = '4f22aeaa-7535-4aaa-b4b7-2484659122c4';

    await bulkUpdateAssignee(ids, assigneeId);

    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toBe('/api/v1/issues/bulk/assignee');
    expect(new URL(url, 'http://localhost').search).toBe('');
    expect(JSON.parse(String(init.body))).toEqual({ ids, assigneeId });
  });
});
