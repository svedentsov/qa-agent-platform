import { afterEach, describe, expect, it } from 'vitest';
import {
  acknowledgePushOperation,
  fingerprintPushOperationPayload,
  preparePushOperation,
  PUSH_OPERATION_JOURNAL_PREFIX,
  readPushOperation,
} from './pushOperationJournal';

const projectId = '10000000-0000-0000-0000-000000000001';
const runId = '20000000-0000-0000-0000-000000000001';
const now = Date.parse('2026-08-01T12:00:00.000Z');
const firstUuid = '30000000-0000-0000-0000-000000000001';
const secondUuid = '30000000-0000-0000-0000-000000000002';

afterEach(() => {
  window.sessionStorage.clear();
});

describe('Push operation journal', () => {
  it('replays one generation and rotates after a lifecycle transition', async () => {
    const requestFingerprint = await fingerprintPushOperationPayload({
      reasonCode: 'USER_TECHNICAL_RETRY',
    });
    const first = preparePushOperation({
      kind: 'run-retry',
      scope: [projectId, runId],
      requestFingerprint,
      lifecycleToken: requestFingerprint,
    }, now, () => firstUuid);
    acknowledgePushOperation('run-retry', [projectId, runId], now + 1_000);
    const replay = preparePushOperation({
      kind: 'run-retry',
      scope: [projectId, runId],
      requestFingerprint,
      lifecycleToken: requestFingerprint,
    }, now + 2_000, () => secondUuid);
    const nextLifecycle = await fingerprintPushOperationPayload({
      attempt: 2,
      reasonCode: 'USER_TECHNICAL_RETRY',
    });
    const next = preparePushOperation({
      kind: 'run-retry',
      scope: [projectId, runId],
      requestFingerprint,
      lifecycleToken: nextLifecycle,
    }, now + 3_000, () => secondUuid);

    expect(replay.idempotencyKey).toBe(first.idempotencyKey);
    expect(next.generation).toBe(2);
    expect(next.idempotencyKey).toBe(
      `push-op-v1:run-retry:g2:${secondUuid}`,
    );
  });

  it('captures a stable occurredAt and persists fingerprints only', async () => {
    const privatePayload = {
      title: 'Private title',
      description: 'recipient@example.test',
    };
    const fingerprint = await fingerprintPushOperationPayload(privatePayload);
    const first = preparePushOperation({
      kind: 'personalization-send',
      scope: [projectId, runId],
      requestFingerprint: fingerprint,
      lifecycleToken: fingerprint,
      captureOccurredAt: true,
    }, now, () => firstUuid);
    const replay = preparePushOperation({
      kind: 'personalization-send',
      scope: [projectId, runId],
      requestFingerprint: fingerprint,
      lifecycleToken: fingerprint,
      captureOccurredAt: true,
    }, now + 5_000, () => secondUuid);
    const persisted = window.sessionStorage.getItem(
      window.sessionStorage.key(0) ?? '',
    ) ?? '';

    expect(replay.idempotencyKey).toBe(first.idempotencyKey);
    expect(replay.occurredAt).toBe(first.occurredAt);
    expect(persisted).toContain(fingerprint);
    expect(persisted).not.toContain(privatePayload.title);
    expect(persisted).not.toContain(privatePayload.description);
    expect(window.sessionStorage.key(0)).toMatch(
      new RegExp(`^${PUSH_OPERATION_JOURNAL_PREFIX}`),
    );
  });

  it('discards a legacy generation-zero record before creating a current operation', async () => {
    const fingerprint = await fingerprintPushOperationPayload({ row: runId });
    const storageKey = `${PUSH_OPERATION_JOURNAL_PREFIX}row-retry:`
      + `${projectId}:${runId}`;
    window.sessionStorage.setItem(storageKey, JSON.stringify({
      version: 3,
      kind: 'row-retry',
      scope: [projectId, runId],
      requestFingerprint: fingerprint,
      lifecycleToken: fingerprint,
      generation: 0,
      idempotencyKey: 'legacy-row-retry-key',
      createdAt: new Date(now).toISOString(),
      occurredAt: null,
      state: 'PENDING',
    }));

    expect(readPushOperation(
      'row-retry',
      [projectId, runId],
      now + 1_000,
    )).toBeNull();
    expect(window.sessionStorage.getItem(storageKey)).toBeNull();
    const rotated = preparePushOperation({
      kind: 'row-retry',
      scope: [projectId, runId],
      requestFingerprint: fingerprint,
      lifecycleToken: fingerprint,
    }, now + 2_000, () => firstUuid);
    expect(rotated.generation).toBe(1);
    expect(rotated.idempotencyKey).toBe(
      `push-op-v1:row-retry:g1:${firstUuid}`,
    );
    expect(readPushOperation(
      'row-retry',
      [projectId, runId],
      now + 2_000,
    )?.idempotencyKey).toBe(rotated.idempotencyKey);
  });

  it('purges a tampered versioned key instead of sending it', async () => {
    const requestFingerprint = await fingerprintPushOperationPayload({
      reasonCode: 'USER_TECHNICAL_RETRY',
    });
    const storageKey = `${PUSH_OPERATION_JOURNAL_PREFIX}run-retry:`
      + `${projectId}:${runId}`;
    window.sessionStorage.setItem(storageKey, JSON.stringify({
      version: 3,
      kind: 'run-retry',
      scope: [projectId, runId],
      requestFingerprint,
      lifecycleToken: requestFingerprint,
      generation: 1,
      idempotencyKey: 'push-op-v3:run-retry:g1:not-a-uuid',
      createdAt: new Date(now).toISOString(),
      occurredAt: null,
      state: 'PENDING',
    }));

    expect(readPushOperation(
      'run-retry',
      [projectId, runId],
      now + 1_000,
    )).toBeNull();
    expect(window.sessionStorage.getItem(storageKey)).toBeNull();
  });
});
