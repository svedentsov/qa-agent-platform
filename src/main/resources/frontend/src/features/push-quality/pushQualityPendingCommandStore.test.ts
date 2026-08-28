import { afterEach, describe, expect, it } from 'vitest';
import {
  clearPendingPushRowCommand,
  clearPendingCorrectedRunKey,
  clearPendingPushRowRetryKey,
  ensurePendingCorrectedRunKey,
  ensurePendingPushRowCommand,
  ensurePendingPushRowRetryKey,
  fingerprintPushRowEvaluationRequest,
  fingerprintPushCorrectedRunRequest,
  loadPendingPushRowCommand,
  markPendingPushRowCommandCreated,
  PUSH_QUALITY_PENDING_CORRECTED_RUN_PREFIX,
  PUSH_QUALITY_PENDING_COMMAND_PREFIX,
  PUSH_QUALITY_PENDING_RETRY_PREFIX,
} from './pushQualityPendingCommandStore';
import {
  PUSH_OPERATION_JOURNAL_PREFIX,
  readPushOperation,
} from './pushOperationJournal';

const runId = '20000000-0000-0000-0000-000000000001';
const rowId = '40000000-0000-0000-0000-000000000001';
const sourceRowEvaluationId =
  '50000000-0000-0000-0000-000000000001';
const createdRowEvaluationId =
  '50000000-0000-0000-0000-000000000002';
const now = Date.parse('2026-07-29T12:00:00.000Z');

afterEach(() => {
  window.sessionStorage.clear();
});

describe('pending push row command storage', () => {
  it('reuses a key by SHA-256 fingerprint without persisting private text', async () => {
    const request = {
      mode: 'EDITED_CONTENT' as const,
      title: 'Секретный заголовок',
      description: 'Персональный идентификатор 123-45-6789',
      insightTitle: 'Секретный инсайт',
      insightDescription: 'Приватные признаки пользователя',
      semanticCachePolicy: 'BYPASS' as const,
      reason: 'Причина с приватным контекстом',
    };
    const requestFingerprint =
      await fingerprintPushRowEvaluationRequest(request);
    let keyNumber = 0;
    const input = {
      runId,
      rowId,
      sourceRowEvaluationId,
      sourceEtag: '"push-row-2"',
      mode: request.mode,
      semanticCachePolicy: request.semanticCachePolicy,
      requestFingerprint,
    };

    const first = ensurePendingPushRowCommand(
      input,
      () => `command-key-${++keyNumber}`,
      now,
    );
    const second = ensurePendingPushRowCommand(
      input,
      () => `command-key-${++keyNumber}`,
      now + 1_000,
    );

    expect(second.idempotencyKey).toBe(first.idempotencyKey);
    expect(requestFingerprint).toMatch(/^[0-9a-f]{64}$/);
    const persisted = Array.from(
      { length: window.sessionStorage.length },
      (_, index) => window.sessionStorage.getItem(
        window.sessionStorage.key(index) ?? '',
      ) ?? '',
    ).join('');
    expect(persisted).not.toContain(request.title);
    expect(persisted).not.toContain(request.description);
    expect(persisted).not.toContain(request.insightTitle);
    expect(persisted).not.toContain(request.insightDescription);
    expect(persisted).not.toContain(request.reason);
    expect(persisted).toContain(requestFingerprint);
    const keys = Array.from(
      { length: window.sessionStorage.length },
      (_, index) => window.sessionStorage.key(index) ?? '',
    );
    expect(keys).toContainEqual(expect.stringMatching(
      new RegExp(`^${PUSH_OPERATION_JOURNAL_PREFIX}row-create:`),
    ));
    expect(keys).toContainEqual(expect.stringMatching(
      new RegExp(`^${PUSH_QUALITY_PENDING_COMMAND_PREFIX}`),
    ));
    expect(first.idempotencyKey).toMatch(
      /^push-op-v1:row-create:g1:[0-9a-f-]{36}$/,
    );
  });

  it('rotates keys for changed payloads, tracks the accepted pointer and expires', async () => {
    const firstFingerprint = await fingerprintPushRowEvaluationRequest({
      mode: 'SAME_CONTENT',
      semanticCachePolicy: 'ALLOW_REUSE',
      reason: 'Первая причина',
    });
    const changedFingerprint = await fingerprintPushRowEvaluationRequest({
      mode: 'SAME_CONTENT',
      semanticCachePolicy: 'ALLOW_REUSE',
      reason: 'Другая причина',
    });
    const common = {
      runId,
      rowId,
      sourceRowEvaluationId,
      sourceEtag: '"push-row-2"',
      mode: 'SAME_CONTENT' as const,
      semanticCachePolicy: 'ALLOW_REUSE' as const,
    };
    const first = ensurePendingPushRowCommand(
      { ...common, requestFingerprint: firstFingerprint },
      () => 'command-key-1',
      now,
    );
    const changed = ensurePendingPushRowCommand(
      { ...common, requestFingerprint: changedFingerprint },
      () => 'command-key-2',
      now + 1_000,
    );

    expect(changed.idempotencyKey).not.toBe(first.idempotencyKey);
    expect(markPendingPushRowCommandCreated(runId, rowId, {
      rowEvaluationId: createdRowEvaluationId,
      statusUrl: `/api/v1/push-evaluations/${runId}/rows/${rowId}`
        + `/evaluations/${createdRowEvaluationId}`,
    }, now + 2_000)).toMatchObject({
      createdRowEvaluationId,
      statusUrl: expect.stringContaining(createdRowEvaluationId),
    });
    expect(loadPendingPushRowCommand(
      runId,
      rowId,
      now + 61 * 60 * 1_000,
    )).toBeNull();
    expect(window.sessionStorage.length).toBe(0);

    clearPendingPushRowCommand(runId, rowId, now + 61 * 60 * 1_000);
  });

  it('adopts a legacy row-create fixture as generation zero', async () => {
    const requestFingerprint = await fingerprintPushRowEvaluationRequest({
      mode: 'SAME_CONTENT',
      semanticCachePolicy: 'ALLOW_REUSE',
      reason: 'Legacy request fixture',
    });
    const legacyKey = 'legacy-row-create-key';
    window.sessionStorage.setItem(
      `${PUSH_QUALITY_PENDING_COMMAND_PREFIX}${runId}:${rowId}`,
      JSON.stringify({
        version: 2,
        kind: 'ROW_EVALUATION',
        runId,
        rowId,
        sourceRowEvaluationId,
        sourceEtag: '"push-row-2"',
        idempotencyKey: legacyKey,
        mode: 'SAME_CONTENT',
        semanticCachePolicy: 'ALLOW_REUSE',
        requestFingerprint,
        createdAt: new Date(now).toISOString(),
        createdRowEvaluationId: null,
        statusUrl: null,
      }),
    );

    const adopted = ensurePendingPushRowCommand({
      runId,
      rowId,
      sourceRowEvaluationId,
      sourceEtag: '"push-row-2"',
      mode: 'SAME_CONTENT',
      semanticCachePolicy: 'ALLOW_REUSE',
      requestFingerprint,
    }, () => 'must-not-be-used', now + 1_000);

    expect(adopted.idempotencyKey).toBe(legacyKey);
    expect(readPushOperation(
      'row-create',
      [runId, rowId],
      now + 1_000,
    )).toMatchObject({
      generation: 0,
      idempotencyKey: legacyKey,
    });
  });

  it('reuses a technical-retry key until the response is acknowledged', () => {
    let sequence = 0;
    const createKey = () => `retry-key-${++sequence}`;
    const first = ensurePendingPushRowRetryKey(
      runId,
      rowId,
      sourceRowEvaluationId,
      createKey,
      now,
    );
    const replay = ensurePendingPushRowRetryKey(
      runId,
      rowId,
      sourceRowEvaluationId,
      createKey,
      now + 1_000,
    );

    expect(replay).toBe(first);
    expect(window.sessionStorage.key(0)).toMatch(
      new RegExp(`^${PUSH_OPERATION_JOURNAL_PREFIX}row-retry:`),
    );

    clearPendingPushRowRetryKey(
      runId,
      rowId,
      sourceRowEvaluationId,
      now + 1_500,
    );
    expect(ensurePendingPushRowRetryKey(
      runId,
      rowId,
      sourceRowEvaluationId,
      createKey,
      now + 2_000,
    )).not.toBe(first);
  });

  it('adopts and removes a legacy row-retry fixture', () => {
    const legacyKey = 'legacy-row-retry-key';
    const legacyStorageKey = `${PUSH_QUALITY_PENDING_RETRY_PREFIX}`
      + `${runId}:${rowId}:${sourceRowEvaluationId}`;
    window.sessionStorage.setItem(legacyStorageKey, JSON.stringify({
      version: 1,
      kind: 'ROW_EVALUATION_RETRY',
      runId,
      rowId,
      rowEvaluationId: sourceRowEvaluationId,
      idempotencyKey: legacyKey,
      createdAt: new Date(now).toISOString(),
    }));

    expect(ensurePendingPushRowRetryKey(
      runId,
      rowId,
      sourceRowEvaluationId,
      () => 'must-not-be-used',
      now + 1_000,
    )).toBe(legacyKey);
    expect(window.sessionStorage.getItem(legacyStorageKey)).toBeNull();
    expect(readPushOperation(
      'row-retry',
      [runId, rowId, sourceRowEvaluationId],
      now + 1_000,
    )?.generation).toBe(0);
  });

  it('reuses a corrected-run key without persisting the private reason', async () => {
    const reason = 'Исправление согласовано с владельцем кампании';
    const fingerprint = await fingerprintPushCorrectedRunRequest(
      sourceRowEvaluationId,
      7,
      reason,
    );
    let sequence = 0;
    const createKey = () => `corrected-run-key-${++sequence}`;
    const first = ensurePendingCorrectedRunKey(
      runId,
      rowId,
      sourceRowEvaluationId,
      7,
      fingerprint,
      createKey,
      now,
    );
    const replay = ensurePendingCorrectedRunKey(
      runId,
      rowId,
      sourceRowEvaluationId,
      7,
      fingerprint,
      createKey,
      now + 1_000,
    );

    expect(replay).toBe(first);
    const persisted = window.sessionStorage.getItem(
      window.sessionStorage.key(0) ?? '',
    ) ?? '';
    expect(persisted).toContain(fingerprint);
    expect(persisted).not.toContain(reason);
    expect(window.sessionStorage.key(0)).toMatch(
      new RegExp(`^${PUSH_OPERATION_JOURNAL_PREFIX}corrected-run:`),
    );

    clearPendingCorrectedRunKey(
      runId,
      rowId,
      sourceRowEvaluationId,
      now + 1_500,
    );
    expect(readPushOperation(
      'corrected-run',
      [runId, rowId, sourceRowEvaluationId],
      now + 2_000,
    )?.state).toBe('TERMINAL');
  });

  it('adopts and removes a legacy corrected-run fixture', async () => {
    const parentDecisionVersion = 7;
    const requestFingerprint = await fingerprintPushCorrectedRunRequest(
      sourceRowEvaluationId,
      parentDecisionVersion,
      'Legacy corrected-run fixture',
    );
    const legacyKey = 'legacy-corrected-run-key';
    const legacyStorageKey = `${PUSH_QUALITY_PENDING_CORRECTED_RUN_PREFIX}`
      + `${runId}:${rowId}:${sourceRowEvaluationId}`;
    window.sessionStorage.setItem(legacyStorageKey, JSON.stringify({
      version: 1,
      kind: 'CORRECTED_RUN',
      runId,
      rowId,
      rowEvaluationId: sourceRowEvaluationId,
      parentDecisionVersion,
      requestFingerprint,
      idempotencyKey: legacyKey,
      createdAt: new Date(now).toISOString(),
    }));

    expect(ensurePendingCorrectedRunKey(
      runId,
      rowId,
      sourceRowEvaluationId,
      parentDecisionVersion,
      requestFingerprint,
      () => 'must-not-be-used',
      now + 1_000,
    )).toBe(legacyKey);
    expect(window.sessionStorage.getItem(legacyStorageKey)).toBeNull();
    expect(readPushOperation(
      'corrected-run',
      [runId, rowId, sourceRowEvaluationId],
      now + 1_000,
    )?.generation).toBe(0);
  });
});
