import { afterEach, expect, it, vi } from 'vitest';
import { createGoldenExecution, parseGoldenExecutionPreview, previewGoldenExecution, type GoldenExecutionContext } from './pushGoldenExecutionIntakeApi';
const id = '71000000-0000-4000-8000-000000000001';
const context: GoldenExecutionContext = { projectId: id, evaluatorCode: 'TEST_RULE', runId: id, attemptId: id,
  memberId: 'member:1', evaluatorVersionId: id, source: 'PROFILE' };
const preview = () => ({ datasetId: id, datasetRevision: 1, confirmationDigest: 'a'.repeat(64),
  expiresAt: '2026-09-07T20:00:00Z', title: ' safe ', body: null,
  insightTitle: null, insightDescription: null, contentPreparationVersion: 'push-golden-execution-source-original-v2' });
afterEach(() => vi.unstubAllGlobals());
const command = () => ({ datasetId: id, confirmationDigest: 'a'.repeat(64), expectedResult: 'FAIL' as const, rationale: 'author reason' });
const receipt = (existing = false) => ({ candidate: { id, projectId: id, datasetId: id,
  status: 'PENDING_REVIEW', revision: 1, existing }, cleanupPending: false });
it.each([false, true])('creates or returns existing=%s through an allowlisted request and response', async existing => {
  const raw = receipt(existing);
  const fetcher = vi.fn().mockResolvedValue(new Response(JSON.stringify({ ...raw, artifact: 'PRIVATE',
    candidate: { ...raw.candidate, source: 'PRIVATE' } })));
  vi.stubGlobal('fetch', fetcher);
  const body = { ...command(), injected: 'NOT_SENT' };
  expect(await createGoldenExecution(context, body)).toEqual(raw);
  const [url, options] = fetcher.mock.calls[0];
  expect(url).toContain('/members/member%3A1/golden-candidates');
  expect(options.method).toBe('POST'); expect(options.cache).toBe('no-store');
  expect(JSON.parse(options.body)).toEqual(command());
});
it.each(['projectId', 'datasetId'])('rejects receipt from another %s', async key => {
  const raw = receipt(); Object.assign(raw.candidate, { [key]: '71000000-0000-4000-8000-000000000002' });
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify(raw))));
  await expect(createGoldenExecution(context, command())).rejects.toThrow('GOLDEN_INTAKE_RESPONSE_INVALID');
});
it.each([{ rationale: '' }, { rationale: ' '.repeat(10) }, { rationale: 'a'.repeat(4001) }, { confirmationDigest: 'bad' }])(
  'does not send invalid command %j', async patch => {
    const fetcher = vi.fn(); vi.stubGlobal('fetch', fetcher);
    await expect(createGoldenExecution(context, { ...command(), ...patch })).rejects.toThrow('GOLDEN_INTAKE_RESPONSE_INVALID');
    expect(fetcher).not.toHaveBeenCalled();
  });
it('does not retry an uncertain write automatically', async () => {
  const fetcher = vi.fn().mockRejectedValue(new TypeError('network failure')); vi.stubGlobal('fetch', fetcher);
  await expect(createGoldenExecution(context, command())).rejects.toThrow('network failure');
  expect(fetcher).toHaveBeenCalledTimes(1);
});
it('keeps exact preview text and drops fields outside the author projection', () => {
  expect(parseGoldenExecutionPreview({ ...preview(), oracle: 'PRIVATE', source: 'PRIVATE',
    campaignContext: 'legacy-campaign-context', userId: 'legacy-user', locale: 'ru-RU',
    platform: 'ANDROID', campaignType: 'PROMO', subjectGroupKey: 'legacy-group' }, id))
    .toEqual(preview());
});
it.each([{ datasetId: 'foreign' }, { datasetRevision: 0 }, { confirmationDigest: 'bad' }, { expiresAt: 'bad' }, { title: {} },
  { contentPreparationVersion: undefined, redactionChanged: true }, { contentPreparationVersion: 'unknown' }])(
  'rejects malformed preview %j', patch => expect(() => parseGoldenExecutionPreview({ ...preview(), ...patch }, id)).toThrow('GOLDEN_INTAKE_RESPONSE_INVALID'));
it.each(['PROFILE', 'EVALUATOR_TEST'] as const)('uses the exact %s route without caching', async source => {
  const fetcher = vi.fn().mockResolvedValue(new Response(JSON.stringify(preview()))); vi.stubGlobal('fetch', fetcher);
  await previewGoldenExecution({ ...context, source }, id);
  const [url, options] = fetcher.mock.calls[0];
  expect(url).toContain(source === 'PROFILE' ? '/executions/' : `/versions/${id}/test-runs/`);
  expect(url).toContain('/members/member%3A1/golden-candidates/preview?datasetId=');
  expect(options.cache).toBe('no-store');
});
it('does not expose or parse an upstream error body', async () => {
  const json = vi.fn(); vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 409, json }));
  await expect(previewGoldenExecution(context, id)).rejects.toThrow('Не удалось выполнить перенос');
  expect(json).not.toHaveBeenCalled();
});
