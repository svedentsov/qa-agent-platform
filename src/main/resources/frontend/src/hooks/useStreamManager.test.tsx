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
  sendAgentRuntimeControlCommand: vi.fn(),
  toastError: vi.fn(),
}));

vi.mock('../api', () => ({
  api: {
    sendAgentRuntimeControlCommand: mocks.sendAgentRuntimeControlCommand,
  },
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
    mocks.sendAgentRuntimeControlCommand.mockResolvedValue({
      type: 'INTERRUPT',
      accepted: true,
      status: 'CANCELLED',
      message: 'ok',
      handledAt: '2026-06-27T00:00:00.000Z',
    });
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

  it('sends an agent runtime interrupt command when stopping a stream with a task id', async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: {
          retry: false,
        },
      },
    });
    const assistantMessage: Message = {
      id: 'assistant-control',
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
      yield { type: 'task_started', taskId: 'task-control-1' };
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
        'assistant-control',
        [],
      );
    });

    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });

    act(() => {
      result.current.stopStream('assistant-control');
    });

    await act(async () => {
      await streamPromise;
    });

    expect(mocks.sendAgentRuntimeControlCommand).toHaveBeenCalledWith({
      type: 'INTERRUPT',
      taskId: 'task-control-1',
      sessionId: 'session-1',
      message: 'Пользователь остановил генерацию из чата.',
      requestedAt: expect.any(String),
    });
  });

  it('waits for the runtime interrupt command before aborting the stream', async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: {
          retry: false,
        },
      },
    });
    const assistantMessage: Message = {
      id: 'assistant-control-order',
      type: 'assistant',
      text: '',
      createdAt: '2026-06-22T10:00:00.000Z',
      isStreaming: true,
    };
    let abortSeen = false;
    let resolveControl!: () => void;

    queryClient.setQueryData<Message[]>(['messages', 'session-1'], [assistantMessage]);
    mocks.sendAgentRuntimeControlCommand.mockImplementationOnce(() => new Promise((resolve) => {
      resolveControl = () => resolve({
        type: 'INTERRUPT',
        accepted: true,
        status: 'CANCELLED',
        message: 'Запрошено прерывание выполнения агентского режима.',
        handledAt: '2026-06-27T00:00:00.000Z',
      });
    }));
    mocks.streamChatResponse.mockImplementation(async function* (
      _query: string,
      _sessionId: string,
      signal: AbortSignal,
    ) {
      yield { type: 'task_started', taskId: 'task-control-order-1' };
      await new Promise((_resolve, reject) => {
        signal.addEventListener('abort', () => {
          abortSeen = true;
          reject(createAbortError());
        }, { once: true });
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
        'assistant-control-order',
        [],
      );
    });

    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });

    act(() => {
      result.current.stopStream('assistant-control-order');
    });

    await act(async () => {
      await Promise.resolve();
    });
    expect(mocks.sendAgentRuntimeControlCommand).toHaveBeenCalledWith(expect.objectContaining({
      type: 'INTERRUPT',
      taskId: 'task-control-order-1',
      sessionId: 'session-1',
    }));
    expect(abortSeen).toBe(false);

    await act(async () => {
      resolveControl();
      await Promise.resolve();
    });
    await act(async () => {
      await streamPromise;
    });

    expect(abortSeen).toBe(true);
    expect(useStreamingStore.getState().activeStreams.has('assistant-control-order')).toBe(false);
  });

  it('requests backend runtime status and updates the active stream status text', async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: {
          retry: false,
        },
      },
    });
    mocks.sendAgentRuntimeControlCommand.mockResolvedValueOnce({
      type: 'STATUS',
      taskId: 'task-status-1',
      sessionId: 'session-1',
      accepted: true,
      status: 'RUNNING',
      message: 'Статус агентского режима: выполняется.',
      handledAt: '2026-06-27T00:00:00.000Z',
    });
    useStreamingStore.setState({
      activeStreams: new Map([
        ['assistant-status', {
          taskId: 'task-status-1',
          sessionId: 'session-1',
          statusText: null,
          thinkingSteps: [],
          startTime: Date.now(),
          text: '',
          workflowTrace: [],
        }],
      ]),
      abortControllers: new Map(),
    });

    const { result } = renderHook(() => useStreamManager(), {
      wrapper: createWrapper(queryClient),
    });

    await act(async () => {
      await result.current.requestStreamStatus('assistant-status');
    });

    expect(mocks.sendAgentRuntimeControlCommand).toHaveBeenCalledWith({
      type: 'STATUS',
      taskId: 'task-status-1',
      sessionId: 'session-1',
      message: 'Пользователь запросил статус агентского режима из чата.',
      requestedAt: expect.any(String),
    });
    const streamState = useStreamingStore.getState().activeStreams.get('assistant-status');
    expect(streamState?.statusText).toBe('Статус агентского режима: выполняется.');
    expect(streamState?.thinkingSteps).toContainEqual({
      name: 'Статус агентского режима: выполняется.',
      status: 'COMPLETED',
    });
  });

  it('sends runtime steering and updates the active stream status text', async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: {
          retry: false,
        },
      },
    });
    mocks.sendAgentRuntimeControlCommand.mockResolvedValueOnce({
      type: 'STEER',
      accepted: true,
      status: 'STEERED',
      message: 'Инструкция принята и поставлена в очередь активного агентского режима.',
      handledAt: '2026-06-27T00:00:00.000Z',
    });
    useStreamingStore.setState({
      activeStreams: new Map([
        ['assistant-steer', {
          taskId: 'task-steer-1',
          sessionId: 'session-1',
          statusText: null,
          thinkingSteps: [],
          startTime: Date.now(),
          text: '',
          workflowTrace: [],
        }],
      ]),
      abortControllers: new Map(),
    });

    const { result } = renderHook(() => useStreamManager(), {
      wrapper: createWrapper(queryClient),
    });

    let accepted = false;
    await act(async () => {
      accepted = await result.current.requestStreamSteer('assistant-steer', 'prefer the short plan');
    });

    expect(accepted).toBe(true);
    expect(mocks.sendAgentRuntimeControlCommand).toHaveBeenCalledWith({
      type: 'STEER',
      taskId: 'task-steer-1',
      sessionId: 'session-1',
      message: 'prefer the short plan',
      requestedAt: expect.any(String),
    });
    const streamState = useStreamingStore.getState().activeStreams.get('assistant-steer');
    expect(streamState?.statusText).toBe('Инструкция принята и поставлена в очередь активного агентского режима.');
    expect(streamState?.thinkingSteps).toContainEqual({
      name: 'Инструкция принята и поставлена в очередь активного агентского режима.',
      status: 'COMPLETED',
    });
  });

  it('sends runtime resume controls and updates the active stream status text', async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: {
          retry: false,
        },
      },
    });
    mocks.sendAgentRuntimeControlCommand.mockResolvedValueOnce({
      type: 'RESUME',
      accepted: true,
      status: 'RESUMED',
      message: 'Запрошено возобновление выполнения агентского режима.',
      handledAt: '2026-06-27T00:00:00.000Z',
    });
    useStreamingStore.setState({
      activeStreams: new Map([
        ['assistant-resume', {
          taskId: 'task-resume-1',
          sessionId: 'session-1',
          statusText: null,
          thinkingSteps: [],
          startTime: Date.now(),
          text: '',
          workflowTrace: [],
        }],
      ]),
      abortControllers: new Map(),
    });

    const { result } = renderHook(() => useStreamManager(), {
      wrapper: createWrapper(queryClient),
    });

    let accepted = false;
    await act(async () => {
      accepted = await result.current.requestStreamControl('assistant-resume', 'RESUME');
    });

    expect(accepted).toBe(true);
    expect(mocks.sendAgentRuntimeControlCommand).toHaveBeenCalledWith({
      type: 'RESUME',
      taskId: 'task-resume-1',
      sessionId: 'session-1',
      message: 'Пользователь запросил возобновление агентского режима из чата.',
      requestedAt: expect.any(String),
    });
    const streamState = useStreamingStore.getState().activeStreams.get('assistant-resume');
    expect(streamState?.statusText).toBe('Запрошено возобновление выполнения агентского режима.');
    expect(streamState?.thinkingSteps).toContainEqual({
      name: 'Запрошено возобновление выполнения агентского режима.',
      status: 'COMPLETED',
    });
  });

  it('sends runtime cancel controls through the backend control endpoint', async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: {
          retry: false,
        },
      },
    });
    mocks.sendAgentRuntimeControlCommand.mockResolvedValueOnce({
      type: 'CANCEL',
      accepted: true,
      status: 'CANCELLED',
      message: 'Запрошена отмена выполнения агентского режима.',
      handledAt: '2026-06-27T00:00:00.000Z',
    });
    useStreamingStore.setState({
      activeStreams: new Map([
        ['assistant-cancel', {
          taskId: 'task-cancel-1',
          sessionId: 'session-1',
          statusText: null,
          thinkingSteps: [],
          startTime: Date.now(),
          text: '',
          workflowTrace: [],
        }],
      ]),
      abortControllers: new Map(),
    });

    const { result } = renderHook(() => useStreamManager(), {
      wrapper: createWrapper(queryClient),
    });

    let accepted = false;
    await act(async () => {
      accepted = await result.current.requestStreamControl('assistant-cancel', 'CANCEL');
    });

    expect(accepted).toBe(true);
    expect(mocks.sendAgentRuntimeControlCommand).toHaveBeenCalledWith({
      type: 'CANCEL',
      taskId: 'task-cancel-1',
      sessionId: 'session-1',
      message: 'Пользователь отменил выполнение агентского режима из чата.',
      requestedAt: expect.any(String),
    });
    const streamState = useStreamingStore.getState().activeStreams.get('assistant-cancel');
    expect(streamState?.statusText).toBe('Запрошена отмена выполнения агентского режима.');
    expect(streamState?.thinkingSteps).toContainEqual({
      name: 'Запрошена отмена выполнения агентского режима.',
      status: 'COMPLETED',
    });
  });

  it('does not append a runtime control success step when backend rejects the command', async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: {
          retry: false,
        },
      },
    });
    mocks.sendAgentRuntimeControlCommand.mockResolvedValueOnce({
      type: 'REJECT',
      accepted: false,
      status: 'COMPLETED',
      message: 'Команда отклонения проигнорирована: задача уже завершена.',
      handledAt: '2026-06-27T00:00:00.000Z',
    });
    useStreamingStore.setState({
      activeStreams: new Map([
        ['assistant-completed', {
          taskId: 'task-completed-1',
          sessionId: 'session-1',
          statusText: null,
          thinkingSteps: [],
          startTime: Date.now(),
          text: '',
          workflowTrace: [],
        }],
      ]),
      abortControllers: new Map(),
    });

    const { result } = renderHook(() => useStreamManager(), {
      wrapper: createWrapper(queryClient),
    });

    let accepted = true;
    await act(async () => {
      accepted = await result.current.requestStreamControl('assistant-completed', 'REJECT');
    });

    expect(accepted).toBe(false);
    expect(mocks.toastError).toHaveBeenCalledWith('Команда отклонения проигнорирована: задача уже завершена.');
    const streamState = useStreamingStore.getState().activeStreams.get('assistant-completed');
    expect(streamState?.statusText).toBeNull();
    expect(streamState?.thinkingSteps).toEqual([]);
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

  it('keeps streamed sources in active stream state before finalization', async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: {
          retry: false,
        },
      },
    });
    const assistantMessage: Message = {
      id: 'assistant-live-sources',
      type: 'assistant',
      text: '',
      createdAt: '2026-06-22T10:00:00.000Z',
      isStreaming: true,
    };
    const source = {
      sourceName: 'source_text_1.txt',
      textSnippet: 'Live source snippet',
      chunkId: 'source-text-1:c0',
      similarityScore: 0.91,
      metadata: {},
    };

    queryClient.setQueryData<Message[]>(['messages', 'session-1'], [assistantMessage]);
    mocks.streamChatResponse.mockImplementation(async function* (
      _query: string,
      _sessionId: string,
      signal: AbortSignal,
    ) {
      yield { type: 'sources', sources: [source], finalPrompt: 'prompt with live source' };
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
        'assistant-live-sources',
        [],
      );
    });

    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });

    expect(useStreamingStore.getState().activeStreams.get('assistant-live-sources')?.sources)
      .toEqual([source]);
    expect(useStreamingStore.getState().activeStreams.get('assistant-live-sources')?.finalPrompt)
      .toBe('prompt with live source');

    act(() => {
      result.current.stopStream('assistant-live-sources');
    });

    await act(async () => {
      await streamPromise;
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
          { name: 'Поток событий агентского режима открыт', status: 'COMPLETED' },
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

  it('keeps runtime interruption trace for agent mode abort before any content arrives', async () => {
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
            event: 'runtime.interrupted',
            details: {
              status: 'CANCELLED',
              controlCommand: 'INTERRUPT',
              source: 'chat_ui',
            },
          },
        ],
      });
  });
});
