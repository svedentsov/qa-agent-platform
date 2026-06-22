import React, { PropsWithChildren } from 'react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, renderHook } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Message } from '../types';
import { useNotificationStore } from '../state/notificationStore';
import { useSessionStore } from '../state/sessionStore';
import { useStreamingStore } from '../state/streamingStore';
import { useStreamManager } from './useStreamManager';

const mocks = vi.hoisted(() => ({
  streamChatResponse: vi.fn(),
  toastError: vi.fn(),
}));

vi.mock('../api', () => ({
  streamChatResponse: mocks.streamChatResponse,
}));

vi.mock('react-hot-toast', () => ({
  default: {
    error: mocks.toastError,
  },
}));

const createWrapper = (queryClient: QueryClient) => {
  return ({ children }: PropsWithChildren) => (
    <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
  );
};

const createAbortError = () => {
  const error = new Error('aborted');
  error.name = 'AbortError';
  return error;
};

describe('useStreamManager', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    vi.clearAllMocks();
    useStreamingStore.setState({
      activeStreams: new Map(),
      abortControllers: new Map(),
    });
    useSessionStore.setState({
      currentSessionId: 'session-1',
      lastActiveSessionId: 'session-1',
    });
    useNotificationStore.setState({
      notifications: new Set(),
    });
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('keeps already streamed text locally and delays refetch after aborting generation', async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: {
          retry: false,
        },
      },
    });
    const invalidateSpy = vi.spyOn(queryClient, 'invalidateQueries');
    const assistantMessage: Message = {
      id: 'assistant-1',
      type: 'assistant',
      text: '',
      createdAt: '2026-06-22T10:00:00.000Z',
      isStreaming: true,
    };

    queryClient.setQueryData<Message[]>(['messages', 'session-1'], [assistantMessage]);
    mocks.streamChatResponse.mockImplementation(async function* (
      _query: string,
      _sessionId: string,
      signal: AbortSignal,
    ) {
      yield { type: 'content', text: 'partial answer' };
      await new Promise((_resolve, reject) => {
        if (signal.aborted) {
          reject(createAbortError());
          return;
        }
        signal.addEventListener('abort', () => reject(createAbortError()), { once: true });
      });
    });

    const { result } = renderHook(() => useStreamManager(), {
      wrapper: createWrapper(queryClient),
    });

    let streamPromise!: Promise<void>;
    act(() => {
      streamPromise = result.current.startStream(
        'session-1',
        'question',
        'assistant-1',
        [],
      );
    });

    await act(async () => {
      await vi.advanceTimersByTimeAsync(33);
    });

    expect(useStreamingStore.getState().activeStreams.get('assistant-1')?.text)
      .toBe('partial answer');

    act(() => {
      result.current.stopStream('assistant-1');
    });

    await act(async () => {
      await streamPromise;
    });

    expect(mocks.toastError).not.toHaveBeenCalled();
    expect(useStreamingStore.getState().activeStreams.has('assistant-1')).toBe(false);
    expect(useStreamingStore.getState().abortControllers.has('assistant-1')).toBe(false);
    expect(queryClient.getQueryData<Message[]>(['messages', 'session-1'])?.[0])
      .toMatchObject({
        id: 'assistant-1',
        type: 'assistant',
        text: 'partial answer',
        isStreaming: false,
      });

    expect(invalidateSpy).not.toHaveBeenCalled();

    await act(async () => {
      await vi.advanceTimersByTimeAsync(1999);
    });
    expect(invalidateSpy).not.toHaveBeenCalled();

    await act(async () => {
      await vi.advanceTimersByTimeAsync(1);
    });
    expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: ['messages', 'session-1'] });
    expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: ['chatSessions'] });
  });
});
