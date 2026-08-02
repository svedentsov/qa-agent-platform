import { useCallback, useMemo } from 'react';
import {
  acknowledgePushOperation,
  completePushOperation,
  fingerprintPushOperationPayload,
  preparePushOperation,
  readPushOperation,
  type PreparedPushOperation,
  type PushOperationKind,
} from './pushOperationJournal';

type PrepareOptions = {
  captureOccurredAt?: boolean;
};

export type IdempotentOperation = {
  prepare: (
    requestPayload: unknown,
    lifecyclePayload: unknown,
    options?: PrepareOptions,
  ) => Promise<PreparedPushOperation>;
  prepareTimestamped: (
    requestPayload: Record<string, unknown>,
    lifecyclePayload: unknown,
  ) => Promise<PreparedPushOperation>;
  acknowledge: () => PreparedPushOperation | null;
  complete: () => PreparedPushOperation | null;
  current: () => PreparedPushOperation | null;
};

export const useIdempotentOperation = (
  kind: PushOperationKind,
  scope: readonly string[],
): IdempotentOperation => {
  const scopeIdentity = scope.join(':').toLowerCase();
  const stableScope = useMemo(
    () => scopeIdentity.split(':'),
    [scopeIdentity],
  );

  const prepare = useCallback(async (
    requestPayload: unknown,
    lifecyclePayload: unknown,
    options: PrepareOptions = {},
  ): Promise<PreparedPushOperation> => {
    const [requestFingerprint, lifecycleToken] = await Promise.all([
      fingerprintPushOperationPayload(requestPayload),
      fingerprintPushOperationPayload(lifecyclePayload),
    ]);
    return preparePushOperation({
      kind,
      scope: stableScope,
      requestFingerprint,
      lifecycleToken,
      captureOccurredAt: options.captureOccurredAt,
    });
  }, [kind, stableScope]);

  const prepareTimestamped = useCallback(async (
    requestPayload: Record<string, unknown>,
    lifecyclePayload: unknown,
  ): Promise<PreparedPushOperation> => {
    const lifecycleToken = await fingerprintPushOperationPayload(
      lifecyclePayload,
    );
    const existing = readPushOperation(kind, stableScope);
    if (existing
      && existing.state !== 'TERMINAL'
      && existing.lifecycleToken === lifecycleToken
      && existing.occurredAt) {
      const replayFingerprint = await fingerprintPushOperationPayload({
        ...requestPayload,
        occurredAt: existing.occurredAt,
      });
      if (replayFingerprint === existing.requestFingerprint) {
        return preparePushOperation({
          kind,
          scope: stableScope,
          requestFingerprint: replayFingerprint,
          lifecycleToken,
          occurredAt: existing.occurredAt,
        });
      }
    }
    const occurredAt = new Date().toISOString();
    const requestFingerprint = await fingerprintPushOperationPayload({
      ...requestPayload,
      occurredAt,
    });
    return preparePushOperation({
      kind,
      scope: stableScope,
      requestFingerprint,
      lifecycleToken,
      occurredAt,
    });
  }, [kind, stableScope]);

  const acknowledge = useCallback(
    () => acknowledgePushOperation(kind, stableScope),
    [kind, stableScope],
  );
  const complete = useCallback(
    () => completePushOperation(kind, stableScope),
    [kind, stableScope],
  );
  const current = useCallback(
    () => readPushOperation(kind, stableScope),
    [kind, stableScope],
  );

  return useMemo(() => ({
    prepare,
    prepareTimestamped,
    acknowledge,
    complete,
    current,
  }), [
    acknowledge,
    complete,
    current,
    prepare,
    prepareTimestamped,
  ]);
};
