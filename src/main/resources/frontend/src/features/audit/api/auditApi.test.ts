import { afterEach, describe, expect, it, vi } from 'vitest';
import { auditApi, AuditApiError, auditListSearch } from './auditApi';

const jsonResponse = (body: unknown, status = 200) => new Response(JSON.stringify(body), {
  status,
  headers: { 'Content-Type': 'application/json' },
});

describe('auditApi', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('передаёт только typed filters, opaque cursor и запрещает browser cache', async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse({
      items: [], hasMore: false, snapshotAt: '2026-07-16T10:00:00Z', sourceHealth: [], appliedFilters: {},
    }));
    vi.stubGlobal('fetch', fetchMock);

    await auditApi.listEvents({
      categories: ['SECURITY_ACCESS', 'CONTROL_PLANE'],
      outcomes: ['DENIED'],
      projectId: '550e8400-e29b-41d4-a716-446655440000',
      requestId: 'request-1',
    }, 'signed.cursor', 50);

    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    const parsed = new URL(url, 'http://localhost');
    expect(parsed.pathname).toBe('/api/v1/audit/events');
    expect(parsed.searchParams.getAll('category')).toEqual(['SECURITY_ACCESS', 'CONTROL_PLANE']);
    expect(parsed.searchParams.get('cursor')).toBe('signed.cursor');
    expect(parsed.searchParams.get('requestId')).toBe('request-1');
    expect(init).toEqual(expect.objectContaining({ credentials: 'same-origin', cache: 'no-store', method: 'GET' }));
  });

  it('не добавляет cursor, если строится shareable filter query', () => {
    const search = auditListSearch({ traceId: '0123456789abcdef0123456789abcdef' });
    expect(new URLSearchParams(search).has('cursor')).toBe(false);
  });

  it('сохраняет стабильный server error code и diagnostic reference', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(jsonResponse({
      code: 'AUDIT_CURSOR_INVALID',
      message: 'Курсор устарел',
      diagnosticReference: 'audit-api-42',
    }, 400)));

    await expect(auditApi.listEvents({}, 'bad')).rejects.toEqual(expect.objectContaining<AuditApiError>({
      status: 400,
      code: 'AUDIT_CURSOR_INVALID',
      diagnosticReference: 'audit-api-42',
    }));
  });

  it('probe не отправляет cursor/limit, related ограничен, sensitive использует POST', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(jsonResponse({ hasNewEvents: false, newestRecordedAt: null, checkedAt: '2026-07-16T10:01:00Z' }))
      .mockResolvedValueOnce(jsonResponse({ items: [] }))
      .mockResolvedValueOnce(jsonResponse({ event: {}, changes: [], metadata: {}, restrictedFieldsOmitted: false }));
    vi.stubGlobal('fetch', fetchMock);

    await auditApi.newEvents({ outcomes: ['FAILURE'] }, '2026-07-16T10:00:00Z');
    await auditApi.relatedEvents('11111111-1111-4111-8111-111111111111');
    await auditApi.sensitiveView('11111111-1111-4111-8111-111111111111');

    const probeUrl = new URL(fetchMock.mock.calls[0][0] as string, 'http://localhost');
    expect(probeUrl.pathname).toBe('/api/v1/audit/events/new');
    expect(probeUrl.searchParams.get('sinceSnapshot')).toBe('2026-07-16T10:00:00Z');
    expect(probeUrl.searchParams.has('cursor')).toBe(false);
    expect(probeUrl.searchParams.has('limit')).toBe(false);
    expect(fetchMock.mock.calls[1][0]).toContain('/related?limit=100');
    expect(fetchMock.mock.calls[2][1]).toEqual(expect.objectContaining({ method: 'POST', cache: 'no-store' }));
  });

  it('создаёт export с текущими filters и передаёт one-time token только заголовком download', async () => {
    const token = 'one-time-token-that-is-long-enough-for-server-check';
    const jobId = '33333333-3333-4333-8333-333333333333';
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(jsonResponse({
        jobId, status: 'PENDING', downloadToken: token,
        snapshotAt: '2026-07-16T10:00:00Z', expiresAt: '2026-07-16T10:15:00Z',
      }, 202))
      .mockResolvedValueOnce(jsonResponse({
        jobId, status: 'COMPLETED', format: 'CSV', snapshotAt: '2026-07-16T10:00:00Z',
        rowCount: 2, byteCount: 128, downloadUrl: `/api/v1/audit/exports/${jobId}/download`,
        createdAt: '2026-07-16T10:00:00Z', completedAt: '2026-07-16T10:00:02Z', expiresAt: '2026-07-16T10:15:00Z',
      }))
      .mockResolvedValueOnce(new Response('eventId\n1', {
        status: 200,
        headers: {
          'Content-Type': 'text/csv',
          'Content-Disposition': `attachment; filename="audit-${jobId}.csv"`,
        },
      }));
    vi.stubGlobal('fetch', fetchMock);

    await auditApi.createExport('CSV', 'Europe/Moscow', {
      from: '2026-07-15T10:00:00Z',
      categories: ['SECURITY_ACCESS'],
      requestId: 'request-1',
    });
    await auditApi.exportStatus(jobId);
    const downloaded = await auditApi.downloadExport(jobId, token);

    const createInit = fetchMock.mock.calls[0][1] as RequestInit;
    expect(JSON.parse(String(createInit.body))).toEqual({
      format: 'CSV',
      timezone: 'Europe/Moscow',
      filters: {
        from: '2026-07-15T10:00:00Z',
        categories: ['SECURITY_ACCESS'],
        requestId: 'request-1',
      },
    });
    const [downloadUrl, downloadInit] = fetchMock.mock.calls[2] as [string, RequestInit];
    expect(downloadUrl).not.toContain(token);
    expect(new Headers(downloadInit.headers).get('X-Audit-Download-Token')).toBe(token);
    expect(downloaded.filename).toBe(`audit-${jobId}.csv`);
  });
});
