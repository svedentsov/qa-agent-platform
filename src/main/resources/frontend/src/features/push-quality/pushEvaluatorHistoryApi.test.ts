import { afterEach, describe, expect, it, vi } from 'vitest';
import { listPushEvaluatorHistory, parseEvaluatorHistory } from './pushEvaluatorHistoryApi';
import { evaluatorHistoryPage } from './pushEvaluatorHistoryFixtures.testSupport';
import { diagnosticContext, diagnosticId } from './pushEvaluatorDiagnosticFixtures.testSupport';

const parse = (value: unknown) => parseEvaluatorHistory(value, diagnosticContext.projectId, diagnosticContext.evaluatorCode);
afterEach(() => vi.unstubAllGlobals());
describe('mixed history projection', () => {
  it('keeps both types and never fabricates a diagnostic profile', () => {
    const page = parse(evaluatorHistoryPage());
    expect(page.items.map(item => item.entryType)).toEqual(['EVALUATOR_TEST', 'PROFILE']);
    expect(page.items[0].profileExecution).toBeNull();
    expect(page.items[0].diagnosticRun?.failedRows).toBe(1);
    expect(page.items[1].profileExecution?.profileVersion).toBe(1);
  });
  it('accepts the persisted WARN run verdict instead of rejecting the whole history page', () => {
    const raw = evaluatorHistoryPage();
    raw.items[1].profileExecution!.runVerdict = 'WARN';
    expect(parse(raw).items[1].profileExecution?.runVerdict).toBe('WARN');
  });
  it('projects only public metadata into cache', () => {
    const raw = evaluatorHistoryPage();
    Object.assign(raw, { protectedOracle: 'TOP_SECRET' });
    Object.assign(raw.items[0], { inputValues: 'TOP_SECRET' });
    Object.assign(raw.items[0].diagnosticRun!, { executionMaterial: 'TOP_SECRET', profileId: diagnosticId(90) });
    Object.assign(raw.items[1].profileExecution!, { llmRequest: 'TOP_SECRET' });
    expect(JSON.stringify(parse(raw))).not.toContain('TOP_SECRET');
    expect(parse(raw).items[0].diagnosticRun).not.toHaveProperty('profileId');
  });
  it.each([
    ['project', (page: any) => page.projectId = diagnosticId(99)],
    ['nested project', (page: any) => page.items[0].diagnosticRun.projectId = diagnosticId(99)],
    ['code', (page: any) => page.items[0].diagnosticRun.evaluatorCode = 'OTHER_CHECK'],
    ['exact version', (page: any) => page.items[0].diagnosticRun.evaluatorVersionId = diagnosticId(99)],
    ['run', (page: any) => page.items[0].diagnosticRun.runId = diagnosticId(99)],
    ['version number', (page: any) => page.items[0].evaluatorVersion = 0],
    ['type', (page: any) => page.items[0].entryType = 'UNKNOWN'],
    ['dual source', (page: any) => page.items[0].profileExecution = page.items[1].profileExecution],
    ['missing source', (page: any) => page.items[0].diagnosticRun = null],
    ['status renamed', (page: any) => page.items[0].status = 'COMPLETED'],
    ['timestamp basis', (page: any) => page.items[0].occurredAt = '2026-09-07T08:00:01Z'],
    ['progress', (page: any) => page.items[0].diagnosticRun.totalRows = 2],
    ['missing completion', (page: any) => page.items[0].diagnosticRun.completedAt = null],
    ['missing retry parent', (page: any) => page.items[0].diagnosticRun.attempt = 2],
    ['duplicate', (page: any) => page.items.push(page.items[0])],
    ['limit', (page: any) => page.limit = 1],
    ['cursor', (page: any) => page.nextCursor = 'a'.repeat(513)],
    ['profile metadata', (page: any) => page.items[1].profileExecution.profileId = null],
  ])('rejects inconsistent %s without a partial success', (_label, mutate) => {
    const raw = evaluatorHistoryPage(); mutate(raw); expect(() => parse(raw)).toThrow('несовместимую историю');
  });
  it('requests the additive endpoint with filters, no-store and abort signal', async () => {
    const fetcher = vi.fn().mockResolvedValue({ ok: true, json: async () => evaluatorHistoryPage() }); vi.stubGlobal('fetch', fetcher);
    const signal = new AbortController().signal;
    await listPushEvaluatorHistory(diagnosticContext.projectId, diagnosticContext.evaluatorCode,
      { type: 'EVALUATOR_TEST', status: 'FAILED', evaluatorVersionId: diagnosticContext.evaluatorVersionId, cursor: 'opaque', limit: 25 }, signal);
    const [url, options] = fetcher.mock.calls[0];
    expect(url).toContain('/history?'); expect(url).toContain('type=EVALUATOR_TEST'); expect(url).toContain('evaluatorVersionId=');
    expect(options).toMatchObject({ signal, cache: 'no-store', credentials: 'same-origin' }); expect(options.body).toBeUndefined();
  });
  it('does not expose an upstream error body', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 503, json: async () => ({ message: 'SECRET' }) }));
    await expect(listPushEvaluatorHistory(diagnosticContext.projectId, diagnosticContext.evaluatorCode)).rejects.toThrow('Не удалось загрузить историю');
  });
});
