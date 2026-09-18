import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import {
  PushAsyncState,
  resolvePushAsyncState,
  type PushAsyncResource,
} from './PushAsyncState';

const resource = <T,>(
  overrides: Partial<PushAsyncResource<T>> = {},
): PushAsyncResource<T> => ({
  data: undefined,
  error: null,
  isError: false,
  isFetching: false,
  isLoading: false,
  isPending: false,
  refetch: vi.fn(),
  ...overrides,
});

describe('resolvePushAsyncState', () => {
  it('distinguishes loading, hard error, stale error and refreshing data', () => {
    expect(resolvePushAsyncState(resource({ isLoading: true })).phase)
      .toBe('loading');
    expect(resolvePushAsyncState(resource({
      error: new Error('offline'),
      isError: true,
    })).phase).toBe('error');
    expect(resolvePushAsyncState(resource({
      data: { value: 1 },
      error: new Error('offline'),
      isError: true,
    })).phase).toBe('stale-error');
    expect(resolvePushAsyncState(resource({
      data: { value: 1 },
      isFetching: true,
    })).phase).toBe('refreshing');
  });
});

describe('PushAsyncState', () => {
  it('does not render plausible business data after a rejected first load', () => {
    const refetch = vi.fn();
    render(
      <PushAsyncState
        label="готовность"
        resource={resource({
          error: new Error('connection lost'),
          isError: true,
          refetch,
        })}
      >
        {() => <span>Блокирующих причин нет</span>}
      </PushAsyncState>,
    );

    expect(screen.getByRole('alert').textContent).toContain('Сервер или сеть временно недоступны');
    expect(screen.queryByText('Блокирующих причин нет')).toBeNull();
    fireEvent.click(screen.getByRole('button', {
      name: 'Повторить загрузку: готовность',
    }));
    expect(refetch).toHaveBeenCalledTimes(1);
  });

  it('marks cached data stale and keeps an accessible retry', () => {
    const refetch = vi.fn();
    render(
      <PushAsyncState
        label="перестановочный тест"
        resource={resource({
          data: { sampleSize: 42 },
          error: new Error('timeout'),
          isError: true,
          refetch,
        })}
      >
        {(data) => <span>Выборка: {data.sampleSize}</span>}
      </PushAsyncState>,
    );

    expect(screen.getByRole('alert').textContent).toContain(
      'Показаны ранее загруженные данные',
    );
    expect(screen.getByText('Выборка: 42')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', {
      name: 'Повторить загрузку: перестановочный тест',
    }));
    expect(refetch).toHaveBeenCalledTimes(1);
  });
});
