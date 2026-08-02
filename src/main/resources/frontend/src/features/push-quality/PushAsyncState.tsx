import {
  Button,
  MessageBar,
  MessageBarBody,
  Spinner,
} from '@fluentui/react-components';
import React from 'react';
import { pushErrorText } from './pushQualityLabels';

export type PushAsyncPhase =
  | 'idle'
  | 'loading'
  | 'ready'
  | 'refreshing'
  | 'error'
  | 'stale-error';

export type PushAsyncResource<T> = {
  data: T | undefined;
  error: unknown;
  isError: boolean;
  isFetching: boolean;
  isLoading: boolean;
  isPending?: boolean;
  refetch: () => unknown;
};

export type PushAsyncSnapshot<T> = {
  data: T | undefined;
  error: unknown;
  phase: PushAsyncPhase;
};

export const resolvePushAsyncState = <T,>(
  resource: Omit<PushAsyncResource<T>, 'refetch'>,
  enabled = true,
): PushAsyncSnapshot<T> => {
  if (!enabled) {
    return { data: undefined, error: null, phase: 'idle' };
  }
  const hasData = resource.data !== undefined;
  if (resource.isError) {
    return {
      data: resource.data,
      error: resource.error,
      phase: hasData ? 'stale-error' : 'error',
    };
  }
  if (!hasData && (
    resource.isLoading
    || resource.isFetching
    || resource.isPending
  )) {
    return { data: undefined, error: null, phase: 'loading' };
  }
  if (hasData && resource.isFetching) {
    return { data: resource.data, error: null, phase: 'refreshing' };
  }
  if (hasData) {
    return { data: resource.data, error: null, phase: 'ready' };
  }
  return { data: undefined, error: null, phase: 'loading' };
};

type Props<T> = {
  children: (data: T) => React.ReactNode;
  className?: string;
  enabled?: boolean;
  label: string;
  resource: PushAsyncResource<T>;
};

export const PushAsyncState = <T,>({
  children,
  className,
  enabled = true,
  label,
  resource,
}: Props<T>) => {
  const snapshot = resolvePushAsyncState(resource, enabled);
  if (snapshot.phase === 'idle') return null;
  if (snapshot.phase === 'loading') {
    return (
      <div
        aria-live="polite"
        className={className}
        data-push-async-state="loading"
        role="status"
      >
        <Spinner label={`Загрузка: ${label}`} size="tiny" />
      </div>
    );
  }

  const retry = () => {
    void resource.refetch();
  };
  const message = pushErrorText(
    snapshot.error,
    `Не удалось загрузить: ${label}`,
  );

  if (snapshot.phase === 'error') {
    return (
      <div
        className={className}
        data-push-async-state="error"
        role="alert"
      >
        <MessageBar intent="error">
          <MessageBarBody>
            <span>{message}</span>{' '}
            <Button
              appearance="transparent"
              aria-label={`Повторить загрузку: ${label}`}
              onClick={retry}
              size="small"
            >
              Повторить
            </Button>
          </MessageBarBody>
        </MessageBar>
      </div>
    );
  }

  return (
    <div
      aria-busy={snapshot.phase === 'refreshing'}
      className={className}
      data-push-async-state={snapshot.phase}
    >
      {snapshot.phase === 'stale-error' && (
        <div role="alert">
          <MessageBar intent="warning">
            <MessageBarBody>
              <span>
                Показаны ранее загруженные данные. {message}
              </span>{' '}
              <Button
                appearance="transparent"
                aria-label={`Повторить загрузку: ${label}`}
                onClick={retry}
                size="small"
              >
                Повторить
              </Button>
            </MessageBarBody>
          </MessageBar>
        </div>
      )}
      {snapshot.phase === 'refreshing' && (
        <div aria-live="polite" role="status">
          <Spinner label={`Обновление: ${label}`} size="tiny" />
        </div>
      )}
      {snapshot.data !== undefined && children(snapshot.data)}
    </div>
  );
};
