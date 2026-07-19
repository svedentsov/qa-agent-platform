import { afterEach, describe, expect, it } from 'vitest';
import {
  clearPendingStartCommand,
  loadPendingStartCommand,
  peekPendingStartCommand,
  savePendingStartCommand,
} from './qaAssistantPendingCommandStore';
import type { QaAssistantScope, StartRunRequest } from './types';

const scope: QaAssistantScope = {
  tenantId: 'tenant-a',
  projectId: '41800000-0000-4000-8000-000000000001',
  sessionId: '41800000-0000-4000-8000-000000000002',
  workspaceId: '41800000-0000-4000-8000-000000000003',
};

const request = (requestedAt = new Date().toISOString()): StartRunRequest => ({
  scope,
  runId: '41800000-0000-4000-8000-000000000004',
  planHash: 'a'.repeat(64),
  executionConfirmed: true,
  dangerousApproval: null,
  idempotencyKey: 'j8-run-exact',
  requestedAt,
});

describe('qaAssistantPendingCommandStore', () => {
  afterEach(() => window.sessionStorage.clear());

  it('restores the exact temporary start command in the same browser tab', () => {
    const pending = { fingerprint: `${'a'.repeat(64)}||`, request: request() };

    expect(savePendingStartCommand(scope, pending)).toBe(true);
    expect(peekPendingStartCommand(scope)).toEqual(pending);
    expect(loadPendingStartCommand(scope, pending.fingerprint)).toEqual(pending);
  });

  it('removes a damaged, foreign, expired, or different-plan command', () => {
    const fingerprint = `${'a'.repeat(64)}||`;
    expect(savePendingStartCommand(scope, { fingerprint, request: request() })).toBe(true);
    expect(loadPendingStartCommand(scope, `${'b'.repeat(64)}||`)).toBeNull();

    expect(savePendingStartCommand(scope, { fingerprint, request: request() })).toBe(true);
    const otherScope = { ...scope, workspaceId: '41800000-0000-4000-8000-000000000099' };
    expect(loadPendingStartCommand(otherScope, fingerprint)).toBeNull();

    const expiredAt = new Date(Date.now() - 31 * 60 * 1_000).toISOString();
    expect(savePendingStartCommand(scope, {
      fingerprint,
      request: request(expiredAt),
    })).toBe(false);

    window.sessionStorage.setItem(
      Object.keys(window.sessionStorage)[0] || 'damaged',
      '{not-json',
    );
    expect(loadPendingStartCommand(scope, fingerprint)).toBeNull();
  });

  it('clears the temporary copy after the server accepts the run', () => {
    const pending = { fingerprint: `${'a'.repeat(64)}||`, request: request() };
    savePendingStartCommand(scope, pending);

    clearPendingStartCommand(scope);

    expect(loadPendingStartCommand(scope, pending.fingerprint)).toBeNull();
  });
});
