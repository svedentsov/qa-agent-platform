import { ApiError, buildIdentityHeaders } from '../../api';

export type GoldenExecutionContext = {
  projectId: string; evaluatorCode: string; runId: string; attemptId: string; memberId: string;
  source: 'PROFILE' | 'EVALUATOR_TEST'; evaluatorVersionId: string;
};
export type GoldenExecutionPreview = {
  datasetId: string; datasetRevision: number; confirmationDigest: string; expiresAt: string;
  title: string | null; body: string | null;
  insightTitle: string | null; insightDescription: string | null;
  contentPreparationVersion: 'push-golden-execution-source-original-v2';
};
export type GoldenExecutionCreated = {
  candidate: { id: string; projectId: string; datasetId: string; status: string; revision: number; existing: boolean };
  cleanupPending: boolean;
};
function check(value: unknown): asserts value { if (!value) throw new Error('GOLDEN_INTAKE_RESPONSE_INVALID'); }
const uuid = (value: unknown): string => {
  check(typeof value === 'string' && /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i.test(value)); return value;
};
const object = (value: unknown): Record<string, unknown> => {
  check(value && typeof value === 'object' && !Array.isArray(value)); return value as Record<string, unknown>;
};
function path(context: GoldenExecutionContext) {
  check(/^[A-Z][A-Z0-9_]{2,119}$/.test(context.evaluatorCode) && /^[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}$/.test(context.memberId));
  check(context.source === 'PROFILE' || context.source === 'EVALUATOR_TEST');
  return `/api/v1/projects/${uuid(context.projectId)}/push-evaluators/${encodeURIComponent(context.evaluatorCode)}`
    + (context.source === 'PROFILE' ? '/executions' : `/versions/${uuid(context.evaluatorVersionId)}/test-runs`)
    + `/${uuid(context.runId)}/attempts/${uuid(context.attemptId)}/members/${encodeURIComponent(context.memberId)}/golden-candidates`;
}
export function parseGoldenExecutionPreview(raw: unknown, datasetId: string): GoldenExecutionPreview {
  const value = object(raw);
  check(uuid(value.datasetId) === uuid(datasetId));
  check(Number.isSafeInteger(value.datasetRevision) && Number(value.datasetRevision) > 0);
  check(typeof value.confirmationDigest === 'string' && /^[a-f0-9]{64}$/.test(value.confirmationDigest));
  check(typeof value.expiresAt === 'string' && Number.isFinite(Date.parse(value.expiresAt)));
  check(value.contentPreparationVersion === 'push-golden-execution-source-original-v2');
  const field = (key: string): string | null => {
    const text = value[key];
    if (text === null) return null;
    check(typeof text === 'string' && text.length <= 65536); return text;
  };
  return { datasetId, datasetRevision: Number(value.datasetRevision), confirmationDigest: value.confirmationDigest,
    expiresAt: value.expiresAt, contentPreparationVersion: value.contentPreparationVersion, title: field('title'), body: field('body'),
    insightTitle: field('insightTitle'), insightDescription: field('insightDescription') };
}
async function responseJson(response: Response): Promise<unknown> {
  if (!response.ok) throw new ApiError(response.status, null, 'Не удалось выполнить перенос в Golden. Обновите предпросмотр перед повторной попыткой.');
  try { return await response.json(); } catch { throw new Error('GOLDEN_INTAKE_RESPONSE_INVALID'); }
}
export async function previewGoldenExecution(context: GoldenExecutionContext, datasetId: string, signal?: AbortSignal) {
  const url = path(context) + '/preview?datasetId=' + uuid(datasetId);
  const response = await fetch(url, { signal, cache: 'no-store', credentials: 'same-origin',
    headers: { Accept: 'application/json', ...buildIdentityHeaders(url) } });
  return parseGoldenExecutionPreview(await responseJson(response), datasetId);
}
export async function createGoldenExecution(context: GoldenExecutionContext, body: {
  datasetId: string; confirmationDigest: string; expectedResult: 'PASS' | 'FAIL'; rationale: string;
}): Promise<GoldenExecutionCreated> {
  uuid(body.datasetId);
  check(/^[a-f0-9]{64}$/.test(body.confirmationDigest) && ['PASS', 'FAIL'].includes(body.expectedResult)
    && body.rationale.trim().length > 0 && body.rationale.length <= 4000);
  const url = path(context);
  const value = object(await responseJson(await fetch(url, { method: 'POST', cache: 'no-store', credentials: 'same-origin',
    headers: { Accept: 'application/json', 'Content-Type': 'application/json', ...buildIdentityHeaders(url) },
    body: JSON.stringify({ datasetId: body.datasetId, confirmationDigest: body.confirmationDigest,
      expectedResult: body.expectedResult, rationale: body.rationale }) })));
  const candidate = object(value.candidate);
  check(uuid(candidate.projectId) === context.projectId && uuid(candidate.datasetId) === body.datasetId);
  check(typeof candidate.status === 'string' && ['PENDING_REVIEW', 'IN_REVIEW', 'APPROVED', 'REJECTED', 'EXPIRED'].includes(candidate.status));
  check(Number.isSafeInteger(candidate.revision) && Number(candidate.revision) > 0);
  check(typeof candidate.existing === 'boolean' && typeof value.cleanupPending === 'boolean');
  return { candidate: { id: uuid(candidate.id), projectId: context.projectId, datasetId: body.datasetId,
    status: candidate.status, revision: Number(candidate.revision), existing: candidate.existing }, cleanupPending: value.cleanupPending };
}
