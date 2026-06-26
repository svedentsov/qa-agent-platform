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

  it('keeps already streamed text locally and does not refetch messages after aborting generation', async () => {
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
      await vi.advanceTimersByTimeAsync(2500);
    });
    expect(invalidateSpy).not.toHaveBeenCalled();
  });

  it('stores workflow trace events without appending them to message text', async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: {
          retry: false,
        },
      },
    });
    const assistantMessage: Message = {
      id: 'assistant-trace',
      type: 'assistant',
      text: '',
      createdAt: '2026-06-22T10:00:00.000Z',
      isStreaming: true,
    };

    queryClient.setQueryData<Message[]>(['messages', 'session-1'], [assistantMessage]);
    mocks.streamChatResponse.mockImplementation(async function* () {
      yield {
        type: 'workflow_trace',
        event: 'workflow_completed',
        message: 'Agent workflow trace',
        details: {
          status: 'COMPLETED',
          steps: [{ agentName: 'test-case-generator', status: 'SUCCESS', summary: 'done' }],
        },
      };
      yield { type: 'content', text: 'final answer' };
      yield { type: 'done', message: 'ok' };
    });

    const { result } = renderHook(() => useStreamManager(), {
      wrapper: createWrapper(queryClient),
    });

    let streamPromise!: Promise<void>;
    act(() => {
      streamPromise = result.current.startStream(
        'session-1',
        'question',
        'assistant-trace',
        [],
      );
    });

    await act(async () => {
      await streamPromise;
    });

    expect(queryClient.getQueryData<Message[]>(['messages', 'session-1'])?.[0])
      .toMatchObject({
        id: 'assistant-trace',
        text: 'final answer',
        workflowTrace: [
          {
            event: 'workflow_completed',
            message: 'Agent workflow trace',
            details: {
              status: 'COMPLETED',
            },
          },
        ],
      });
  });

  it('persists status updates as completed process steps', async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: {
          retry: false,
        },
      },
    });
    const assistantMessage: Message = {
      id: 'assistant-status-steps',
      type: 'assistant',
      text: '',
      createdAt: '2026-06-22T10:00:00.000Z',
      isStreaming: true,
    };

    queryClient.setQueryData<Message[]>(['messages', 'session-1'], [assistantMessage]);
    mocks.streamChatResponse.mockImplementation(async function* () {
      yield { type: 'status_update', text: 'Planning agent workflow' };
      yield { type: 'status_update', text: 'Running test-case-generator' };
      yield { type: 'content', text: 'final answer' };
      yield { type: 'done', message: 'ok' };
    });

    const { result } = renderHook(() => useStreamManager(), {
      wrapper: createWrapper(queryClient),
    });

    let streamPromise!: Promise<void>;
    act(() => {
      streamPromise = result.current.startStream(
        'session-1',
        'question',
        'assistant-status-steps',
        [],
      );
    });

    await act(async () => {
      await streamPromise;
    });

    expect(queryClient.getQueryData<Message[]>(['messages', 'session-1'])?.[0])
      .toMatchObject({
        id: 'assistant-status-steps',
        text: 'final answer',
        thinkingProcess: [
          { name: 'Planning agent workflow', status: 'COMPLETED' },
          { name: 'Running test-case-generator', status: 'COMPLETED' },
        ],
      });
  });

  it('normalizes zero fast-route stats from SSE before storing the final message', async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: {
          retry: false,
        },
      },
    });
    const assistantMessage: Message = {
      id: 'assistant-fast-stats',
      type: 'assistant',
      text: '',
      createdAt: '2026-06-22T10:00:00.000Z',
      isStreaming: true,
    };

    queryClient.setQueryData<Message[]>(['messages', 'session-1'], [assistantMessage]);
    mocks.streamChatResponse.mockImplementation(async function* () {
      yield { type: 'content', text: 'fast answer' };
      yield {
        type: 'stats',
        model: 'fast-indexed-extractive',
        totalTokens: 0,
        durationMs: 8,
        tokensPerSecond: 0,
        tokenMetricsApplicable: false,
      };
      yield { type: 'done', message: 'ok' };
    });

    const { result } = renderHook(() => useStreamManager(), {
      wrapper: createWrapper(queryClient),
    });

    let streamPromise!: Promise<void>;
    act(() => {
      streamPromise = result.current.startStream(
        'session-1',
        'question',
        'assistant-fast-stats',
        [],
      );
    });

    await act(async () => {
      await streamPromise;
    });

    expect(queryClient.getQueryData<Message[]>(['messages', 'session-1'])?.[0])
      .toMatchObject({
        id: 'assistant-fast-stats',
        text: 'fast answer',
        generationStats: {
          model: 'fast-indexed-extractive',
          totalTokens: null,
          durationMs: 8,
          tokensPerSecond: null,
          tokenMetricsApplicable: false,
        },
      });
  });

  it('updates cached generation stats as soon as the SSE stats event arrives', async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: {
          retry: false,
        },
      },
    });
    const assistantMessage: Message = {
      id: 'assistant-live-stats',
      type: 'assistant',
      text: '',
      createdAt: '2026-06-22T10:00:00.000Z',
      isStreaming: true,
    };
    let releaseStream!: () => void;
    const streamHold = new Promise<void>(resolve => {
      releaseStream = resolve;
    });

    queryClient.setQueryData<Message[]>(['messages', 'session-1'], [assistantMessage]);
    mocks.streamChatResponse.mockImplementation(async function* () {
      yield { type: 'content', text: 'fast answer' };
      yield {
        type: 'stats',
        model: 'fast-indexed-extractive',
        totalTokens: 0,
        durationMs: 8,
        tokensPerSecond: 0,
        tokenMetricsApplicable: false,
      };
      await streamHold;
      yield { type: 'done', message: 'ok' };
    });

    const { result } = renderHook(() => useStreamManager(), {
      wrapper: createWrapper(queryClient),
    });

    let streamPromise!: Promise<void>;
    act(() => {
      streamPromise = result.current.startStream(
        'session-1',
        'question',
        'assistant-live-stats',
        [],
      );
    });

    await act(async () => {
      await vi.advanceTimersByTimeAsync(33);
    });

    const expectedStats = {
      model: 'fast-indexed-extractive',
      totalTokens: null,
      durationMs: 8,
      tokensPerSecond: null,
      tokenMetricsApplicable: false,
    };
    expect(queryClient.getQueryData<Message[]>(['messages', 'session-1'])?.[0].generationStats)
      .toEqual(expectedStats);
    expect(useStreamingStore.getState().activeStreams.get('assistant-live-stats')?.generationStats)
      .toEqual(expectedStats);

    await act(async () => {
      releaseStream();
      await streamPromise;
    });
  });

  it('keeps an agent-mode SSE lifecycle step when the stream has no workflow trace', async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: {
          retry: false,
        },
      },
    });
    const assistantMessage: Message = {
      id: 'assistant-agent-fast-path',
      type: 'assistant',
      text: '',
      createdAt: '2026-06-22T10:00:00.000Z',
      isStreaming: true,
      interactionMode: 'AGENT',
    };

    queryClient.setQueryData<Message[]>(['messages', 'session-1'], [assistantMessage]);
    mocks.streamChatResponse.mockImplementation(async function* () {
      yield { type: 'content', text: 'fast path answer' };
      yield { type: 'done', message: 'ok' };
    });

    const { result } = renderHook(() => useStreamManager(), {
      wrapper: createWrapper(queryClient),
    });

    let streamPromise!: Promise<void>;
    act(() => {
      streamPromise = result.current.startStream(
        'session-1',
        'question',
        'assistant-agent-fast-path',
        [],
        undefined,
        undefined,
        undefined,
        undefined,
        undefined,
        'AGENT',
      );
    });

    await act(async () => {
      await streamPromise;
    });

    expect(queryClient.getQueryData<Message[]>(['messages', 'session-1'])?.[0])
      .toMatchObject({
        id: 'assistant-agent-fast-path',
        text: 'fast path answer',
        interactionMode: 'AGENT',
        thinkingProcess: [
          { name: 'SSE-поток агентского режима открыт', status: 'COMPLETED' },
        ],
      });
  });

  it('uses workflow trace messages as visible streaming status', async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: {
          retry: false,
        },
      },
    });
    const assistantMessage: Message = {
      id: 'assistant-progress',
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
      yield {
        type: 'workflow_trace',
        event: 'workflow_started',
        message: 'Планирую агентский workflow',
        details: {},
      };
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
        'assistant-progress',
        [],
      );
    });

    await act(async () => {
      await Promise.resolve();
    });

    expect(useStreamingStore.getState().activeStreams.get('assistant-progress')?.statusText)
      .toBe('Планирую агентский workflow');

    act(() => {
      result.current.stopStream('assistant-progress');
    });

    await act(async () => {
      await streamPromise;
    });
  });

  it('keeps a cancelled chat message without agent workflow trace when aborting before any content arrives', async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: {
          retry: false,
        },
      },
    });
    const assistantMessage: Message = {
      id: 'assistant-empty-abort',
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
        'assistant-empty-abort',
        [],
      );
    });

    act(() => {
      result.current.stopStream('assistant-empty-abort');
    });

    await act(async () => {
      await streamPromise;
    });

    const message = queryClient.getQueryData<Message[]>(['messages', 'session-1'])?.[0];
    expect(message)
      .toMatchObject({
        id: 'assistant-empty-abort',
        text: 'Генерация остановлена пользователем.',
        thinkingProcess: [
          {
            name: 'Генерация остановлена пользователем.',
            status: 'COMPLETED',
          },
        ],
      });
    expect(message?.workflowTrace).toBeUndefined();
  });

  it('keeps workflow cancellation trace for agent mode abort before any content arrives', async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: {
          retry: false,
        },
      },
    });
    const assistantMessage: Message = {
      id: 'assistant-agent-empty-abort',
      type: 'assistant',
      text: '',
      createdAt: '2026-06-22T10:00:00.000Z',
      isStreaming: true,
      interactionMode: 'AGENT',
    };

    queryClient.setQueryData<Message[]>(['messages', 'session-1'], [assistantMessage]);
    mocks.streamChatResponse.mockImplementation(async function* (
      _query: string,
      _sessionId: string,
      signal: AbortSignal,
    ) {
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
        'assistant-agent-empty-abort',
        [],
        undefined,
        undefined,
        undefined,
        undefined,
        undefined,
        'AGENT',
      );
    });

    act(() => {
      result.current.stopStream('assistant-agent-empty-abort');
    });

    await act(async () => {
      await streamPromise;
    });

    expect(queryClient.getQueryData<Message[]>(['messages', 'session-1'])?.[0])
      .toMatchObject({
        id: 'assistant-agent-empty-abort',
        text: 'Генерация остановлена пользователем.',
        interactionMode: 'AGENT',
        workflowTrace: [
          {
            event: 'workflow_cancelled',
            details: {
              status: 'CANCELLED',
            },
          },
        ],
      });
  });
});
