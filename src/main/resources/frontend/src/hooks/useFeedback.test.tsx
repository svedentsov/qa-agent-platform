import React, { PropsWithChildren } from 'react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, renderHook, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import toast from 'react-hot-toast';
import { api } from '../api';
import { useFeedback } from './useFeedback';

vi.mock('../api', () => ({
  api: {
    sendFeedback: vi.fn(),
  },
}));

vi.mock('react-hot-toast', () => ({
  default: {
    success: vi.fn(),
    error: vi.fn(),
  },
}));

const wrapper = ({ children }: PropsWithChildren) => (
  <QueryClientProvider client={new QueryClient({ defaultOptions: { mutations: { retry: false } } })}>
    {children}
  </QueryClientProvider>
);

describe('useFeedback', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('confirms a persisted feedback request', async () => {
    vi.mocked(api.sendFeedback).mockResolvedValue(undefined);
    const { result } = renderHook(() => useFeedback(), { wrapper });

    act(() => result.current.mutate({ requestId: 'assistant-1', isHelpful: true }));

    await waitFor(() => expect(result.current.isSuccess).toBe(true));
    expect(toast.success).toHaveBeenCalledWith('Отзыв отправлен');
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('shows a failure instead of a false confirmation', async () => {
    vi.mocked(api.sendFeedback).mockRejectedValue(new Error('db down'));
    const { result } = renderHook(() => useFeedback(), { wrapper });

    act(() => result.current.mutate({ requestId: 'assistant-2', isHelpful: false }));

    await waitFor(() => expect(result.current.isError).toBe(true));
    expect(toast.error).toHaveBeenCalledWith('Ошибка при отправке отзыва: db down');
    expect(toast.success).not.toHaveBeenCalled();
  });
});
