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
  cancelAssistantStream: vi.fn(),
  sendAgentRuntimeControlCommand: vi.fn(),
  toastError: vi.fn(),
  CursorExpiredError: class AssistantStreamCursorExpiredError extends Error {},
  ProtocolError: class AssistantStreamProtocolError extends Error {},
}));

vi.mock('../api', () => ({
  AssistantStreamCursorExpiredError: mocks.CursorExpiredError,
  AssistantStreamProtocolError: mocks.ProtocolError,
  api: {
    cancelAssistantStream: mocks.cancelAssistantStream,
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
    mocks.cancelAssistantStream.mockResolvedValue(undefined);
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
      streamDescriptors: new Map(),
    });
    window.sessionStorage.clear();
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

  it('sends only the last ten prior branch messages while retaining the current turn locally', async () => {
    const queryClient = new QueryClient({defaultOptions: {queries: {retry: false}}});
    const priorHistory: Message[] = Array.from({length: 12}, (_, index) => ({
      id: `prior-${index}`,
      type: index % 2 === 0 ? 'user' : 'assistant',
      text: `prior message ${index}`,
      createdAt: `2026-08-29T10:00:${String(index).padStart(2, '0')}.000Z`,
    }));
    const currentUser: Message = {
      id: 'current-user',
      type: 'user',
      text: 'current query',
      createdAt: '2026-08-29T10:01:00.000Z',
    };
    queryClient.setQueryData<Message[]>(['messages', 'session-1'], [{
      id: 'current-assistant',
      type: 'assistant',
      text: '',
      createdAt: '2026-08-29T10:01:01.000Z',
      isStreaming: true,
    }]);
    mocks.streamChatResponse.mockImplementation(async function* () {
      yield {type: 'done', message: 'ok', outcome: 'SUCCEEDED'};
    });

    const {result} = renderHook(() => useStreamManager(), {wrapper: createWrapper(queryClient)});
    await act(async () => {
      await result.current.startStream(
        'session-1',
        currentUser.text,
        'current-assistant',
        'client-current',
        [...priorHistory, currentUser],
      );
    });

    expect(mocks.streamChatResponse.mock.calls[0][4]).toEqual(priorHistory.slice(-10));
    expect(useStreamingStore.getState().streamDescriptors.get('current-assistant')?.command.history)
      .toEqual([...priorHistory, currentUser]);
    expect(queryClient.getQueryData<Message[]>(['messages', 'session-1'])?.[0]?.parentId)
      .toBe(currentUser.id);
    vi.clearAllTimers();
  });

  it('persists canonical failed outcome metadata only after the terminal event is applied', async () => {
    const queryClient = new QueryClient({defaultOptions: {queries: {retry: false}}});
    queryClient.setQueryData<Message[]>(['messages', 'session-1'], [{
      id: 'assistant-terminal',
      type: 'assistant',
      text: '',
      createdAt: '2026-07-11T10:00:00.000Z',
      isStreaming: true,
    }]);
    mocks.streamChatResponse.mockImplementation(async function* (...args: unknown[]) {
      const options = args[12] as {
        onEventApplied: (metadata: Record<string, unknown>) => void;
      };
      yield {type: 'content', text: 'partial'};
      options.onEventApplied({
        eventId: 'dddddddd-dddd-4ddd-8ddd-000000000001',
        sequence: 0,
        runId: 'cccccccc-cccc-4ccc-8ccc-cccccccccccc',
        sessionId: 'session-1',
        correlationId: 'client-terminal',
        eventType: 'content',
        occurredAt: '2026-07-11T10:00:00.000Z',
        terminal: false,
      });
      yield {
        type: 'error',
        message: 'Provider failed safely',
        outcome: 'PROVIDER_ERROR',
        errorCode: 'PROVIDER_FAILURE',
        diagnosticReference: 'diag-safe-1',
      };
      options.onEventApplied({
        eventId: 'dddddddd-dddd-4ddd-8ddd-000000000002',
        sequence: 1,
        runId: 'cccccccc-cccc-4ccc-8ccc-cccccccccccc',
        sessionId: 'session-1',
        correlationId: 'client-terminal',
        eventType: 'failed',
        occurredAt: '2026-07-11T10:00:01.000Z',
        terminal: true,
      });
    });

    const {result} = renderHook(() => useStreamManager(), {wrapper: createWrapper(queryClient)});
    await act(async () => {
      await result.current.startStream(
        'session-1', 'question', 'assistant-terminal', 'client-terminal', [],
      );
    });

    expect(queryClient.getQueryData<Message[]>(['messages', 'session-1'])?.[0]).toMatchObject({
      text: 'partial',
      error: 'Provider failed safely',
      assistantOutcome: 'PROVIDER_ERROR',
      errorCode: 'PROVIDER_FAILURE',
      errorDiagnosticReference: 'diag-safe-1',
    });
    expect(useStreamingStore.getState().streamDescriptors.get('assistant-terminal')).toMatchObject({
      lastAppliedSequence: 1,
      terminal: true,
      terminalOutcome: 'PROVIDER_ERROR',
      terminalErrorCode: 'PROVIDER_FAILURE',
    });
  });

  it('keeps the sidebar preview non-empty after a terminal error without content', async () => {
    const queryClient = new QueryClient({defaultOptions: {queries: {retry: false}}});
    queryClient.setQueryData<Message[]>(['messages', 'session-1'], [{
      id: 'assistant-source-error',
      type: 'assistant',
      text: '',
      createdAt: '2026-07-20T10:00:00.000Z',
      isStreaming: true,
    }]);
    queryClient.setQueryData(['chatSessions'], [{
      sessionId: 'session-1',
      chatName: 'CHAIN-FAILURE-STREAM',
      lastMessageContent: 'previous preview',
      lastMessageTimestamp: '2026-07-20T09:59:00.000Z',
      pinned: false,
      activeBranches: {},
    }]);
    mocks.streamChatResponse.mockImplementation(async function* () {
      yield {
        type: 'error',
        message: 'The selected source is unavailable.',
        outcome: 'FAILED',
        errorCode: 'INTEGRITY_FAILURE',
      };
    });

    const {result} = renderHook(() => useStreamManager(), {wrapper: createWrapper(queryClient)});
    await act(async () => {
      await result.current.startStream(
        'session-1', 'question', 'assistant-source-error', 'client-source-error', [],
      );
    });

    expect(queryClient.getQueryData<Array<{lastMessageContent: string}>>(['chatSessions'])?.[0])
      .toMatchObject({lastMessageContent: 'The selected source is unavailable.'});
    vi.clearAllTimers();
  });

  it('shows a controlled recovery message when the backend disconnects mid-stream', async () => {
    const queryClient = new QueryClient({defaultOptions: {queries: {retry: false}}});
    queryClient.setQueryData<Message[]>(['messages', 'session-1'], [{
      id: 'assistant-disconnected',
      type: 'assistant',
      text: '',
      createdAt: '2026-07-19T00:00:00.000Z',
      isStreaming: true,
      interactionMode: 'AGENT',
    }]);
    mocks.streamChatResponse.mockImplementation(async function* () {
      throw new TypeError('Failed to fetch');
    });

    const {result} = renderHook(() => useStreamManager(), {wrapper: createWrapper(queryClient)});
    await act(async () => {
      await result.current.startStream(
        'session-1',
        'long running request',
        'assistant-disconnected',
        'client-disconnected',
        [],
        undefined,
        undefined,
        undefined,
        undefined,
        undefined,
        'AGENT',
      );
    });

    const recoveryMessage = 'Соединение с сервером прервано. После восстановления сервиса обновите страницу или повторите запрос.';
    expect(mocks.toastError).toHaveBeenCalledWith(recoveryMessage);
    expect(queryClient.getQueryData<Message[]>(['messages', 'session-1'])?.[0]).toMatchObject({
      id: 'assistant-disconnected',
      error: recoveryMessage,
      isStreaming: false,
    });
    expect(useStreamingStore.getState().activeStreams.has('assistant-disconnected')).toBe(false);
  });

  it('marks an expired cursor for canonical refetch instead of silently restarting the turn', async () => {
    const queryClient = new QueryClient({defaultOptions: {queries: {retry: false}}});
    const invalidateSpy = vi.spyOn(queryClient, 'invalidateQueries');
    queryClient.setQueryData<Message[]>(['messages', 'session-1'], [{
      id: 'assistant-expired',
      type: 'assistant',
      text: 'durable prefix',
      createdAt: '2026-07-11T10:00:00.000Z',
      isStreaming: true,
    }]);
    mocks.streamChatResponse.mockImplementation(async function* () {
      throw new mocks.CursorExpiredError('cursor expired');
    });

    const {result} = renderHook(() => useStreamManager(), {wrapper: createWrapper(queryClient)});
    await act(async () => {
      await result.current.startStream(
        'session-1', 'question', 'assistant-expired', 'stable-client-turn', [],
      );
    });

    expect(useStreamingStore.getState().streamDescriptors.get('assistant-expired')).toMatchObject({
      recoveryReason: 'CURSOR_EXPIRED',
      terminal: false,
      command: {clientTurnId: 'stable-client-turn'},
    });
    expect(invalidateSpy).toHaveBeenCalledWith({queryKey: ['messages', 'session-1']});
    expect(invalidateSpy).toHaveBeenCalledWith({queryKey: ['chatSessions']});
  });

  it('keeps already streamed text locally and reconciles it after durable cancellation', async () => {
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
      _clientTurnId: string,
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
        'client-turn-1',
        [],
      );
    });

    await act(async () => {
      await vi.advanceTimersByTimeAsync(33);
    });

    expect(useStreamingStore.getState().activeStreams.get('assistant-1')?.text)
      .toBe('partial answer');
    expect(mocks.streamChatResponse.mock.calls[0][2]).toBe('client-turn-1');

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

    expect(invalidateSpy).toHaveBeenCalledWith({queryKey: ['messages', 'session-1']});
    expect(invalidateSpy).toHaveBeenCalledWith({queryKey: ['chatSessions']});
    expect(invalidateSpy).toHaveBeenCalledWith({queryKey: ['chatBranches', 'session-1']});
    expect(invalidateSpy).toHaveBeenCalledTimes(3);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(2500);
    });
    expect(invalidateSpy).toHaveBeenCalledTimes(3);
  });

  it('sends an owner-bound durable cancellation when stopping a stream', async () => {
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
      _clientTurnId: string,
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
        'client-turn-control',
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

    expect(mocks.cancelAssistantStream).toHaveBeenCalledWith({
      clientTurnId: 'client-turn-control',
      sessionId: 'session-1',
    });
    expect(mocks.sendAgentRuntimeControlCommand).not.toHaveBeenCalled();
  });

  it('aborts the stream immediately while the runtime interrupt command remains in flight', async () => {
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
    let resolveCancellation!: () => void;

    queryClient.setQueryData<Message[]>(['messages', 'session-1'], [assistantMessage]);
    mocks.cancelAssistantStream.mockImplementationOnce(() => {
      expect(abortSeen).toBe(true);
      return new Promise<void>((resolve) => {
        resolveCancellation = resolve;
      });
    });
    mocks.streamChatResponse.mockImplementation(async function* (
      _query: string,
      _sessionId: string,
      _clientTurnId: string,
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
        'client-turn-control-order',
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
    expect(mocks.cancelAssistantStream).toHaveBeenCalledWith({
      clientTurnId: 'client-turn-control-order',
      sessionId: 'session-1',
    });
    expect(abortSeen).toBe(true);
    await act(async () => {
      await streamPromise;
    });
    expect(useStreamingStore.getState().activeStreams.has('assistant-control-order')).toBe(false);
    expect(useStreamingStore.getState().streamDescriptors.has('assistant-control-order')).toBe(false);
    expect(window.sessionStorage.getItem('qa.assistant.stream-descriptors.v1')).toBe('[]');

    await act(async () => {
      resolveCancellation();
      await Promise.resolve();
    });
  });

  it('requests durable cancellation by client turn even before task_started arrives', async () => {
    const queryClient = new QueryClient({defaultOptions: {queries: {retry: false}}});
    queryClient.setQueryData<Message[]>(['messages', 'session-1'], [{
      id: 'assistant-early-stop',
      type: 'assistant',
      text: '',
      createdAt: '2026-07-18T10:00:00.000Z',
      isStreaming: true,
    }]);
    mocks.streamChatResponse.mockImplementation(async function* (
      _query: string,
      _sessionId: string,
      _clientTurnId: string,
      signal: AbortSignal,
    ) {
      await new Promise((_resolve, reject) => {
        signal.addEventListener('abort', () => reject(createAbortError()), {once: true});
      });
    });

    const {result} = renderHook(() => useStreamManager(), {wrapper: createWrapper(queryClient)});
    let streamPromise!: Promise<void>;
    act(() => {
      streamPromise = result.current.startStream(
        'session-1',
        'question',
        'assistant-early-stop',
        'client-turn-early-stop',
        [],
      );
      result.current.stopStream('assistant-early-stop');
    });

    await act(async () => {
      await streamPromise;
    });

    expect(mocks.cancelAssistantStream).toHaveBeenCalledWith({
      clientTurnId: 'client-turn-early-stop',
      sessionId: 'session-1',
    });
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
        'client-turn-trace',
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

  it('exposes a durable approval trace snapshot while the SSE stream is still pending', async () => {
    const queryClient = new QueryClient({
      defaultOptions: {
        queries: {
          retry: false,
        },
      },
    });
    const assistantMessage: Message = {
      id: 'assistant-live-approval',
      taskId: 'task-live-approval',
      type: 'assistant',
      text: '',
      createdAt: '2026-07-18T10:00:00.000Z',
      interactionMode: 'AGENT',
      isStreaming: true,
    };
    let releaseStream!: () => void;
    const streamHold = new Promise<void>(resolve => {
      releaseStream = resolve;
    });

    queryClient.setQueryData<Message[]>(['messages', 'session-1'], [assistantMessage]);
    mocks.streamChatResponse.mockImplementation(async function* () {
      yield {
        type: 'workflow_trace',
        event: 'turn_committed',
        title: 'Durable workflow trace',
        message: 'The committed assistant trace is available.',
        details: {
          events: [
            {
              event: 'agent_runtime_started',
              title: 'Runtime started',
              details: { status: 'RUNNING' },
            },
            {
              event: 'approval_required',
              title: 'Approval required',
              message: 'Approval is required before the side effect.',
              details: {
                status: 'PENDING_APPROVAL',
                details: {
                  approvalRequired: true,
                  approvalId: 'approval-live-123',
                  target: 'data-subset-masker',
                },
              },
            },
          ],
        },
      };
      await streamHold;
    });

    const { result } = renderHook(() => useStreamManager(), {
      wrapper: createWrapper(queryClient),
    });

    let streamPromise!: Promise<void>;
    act(() => {
      streamPromise = result.current.startStream(
        'session-1',
        'mask a production subset',
        'assistant-live-approval',
        'client-turn-live-approval',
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
      await vi.advanceTimersByTimeAsync(0);
    });

    const pendingTrace = useStreamingStore.getState()
      .activeStreams.get('assistant-live-approval')?.workflowTrace;
    expect(pendingTrace).toEqual([
      {
        event: 'agent_runtime_started',
        title: 'Runtime started',
        message: undefined,
        details: { status: 'RUNNING' },
      },
      {
        event: 'approval_required',
        title: 'Approval required',
        message: 'Approval is required before the side effect.',
        details: {
          status: 'PENDING_APPROVAL',
          details: {
            approvalRequired: true,
            approvalId: 'approval-live-123',
            target: 'data-subset-masker',
          },
        },
      },
    ]);
    expect(pendingTrace?.some(event => event.event === 'turn_committed')).toBe(false);
    expect(useStreamingStore.getState().activeStreams.get('assistant-live-approval')?.statusText)
      .toBe('Approval is required before the side effect.');

    await act(async () => {
      releaseStream();
      await streamPromise;
    });
  });

  it('keeps a typed non-success done status on the finalized assistant message', async () => {
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    const assistantMessage: Message = {
      id: 'assistant-timeout',
      type: 'assistant',
      text: '',
      createdAt: '2026-06-22T10:00:00.000Z',
      isStreaming: true,
      interactionMode: 'AGENT',
    };

    queryClient.setQueryData<Message[]>(['messages', 'session-1'], [assistantMessage]);
    mocks.streamChatResponse.mockImplementation(async function* () {
      yield { type: 'content', text: 'partial grounded answer' };
      yield { type: 'done', message: 'runtime timeout', runtimeStatus: 'TIMEOUT' };
    });

    const { result } = renderHook(() => useStreamManager(), {
      wrapper: createWrapper(queryClient),
    });

    await act(async () => {
      await result.current.startStream(
        'session-1',
        'question',
        'assistant-timeout',
        'client-turn-timeout',
        [],
        undefined,
        undefined,
        undefined,
        undefined,
        undefined,
        'AGENT',
      );
    });

    expect(queryClient.getQueryData<Message[]>(['messages', 'session-1'])?.[0])
      .toMatchObject({
        id: 'assistant-timeout',
        text: 'partial grounded answer',
        runtimeStatus: 'TIMEOUT',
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
      _clientTurnId: string,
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
        'client-turn-live-sources',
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
        'client-turn-status-steps',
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
        'client-turn-fast-stats',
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
        'client-turn-live-stats',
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
        'client-turn-agent-fast-path',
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
      _clientTurnId: string,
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
        'client-turn-progress',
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
      _clientTurnId: string,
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
        'client-turn-empty-abort',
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
      _clientTurnId: string,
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
        'client-turn-agent-empty-abort',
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
        runtimeStatus: 'CANCELLED',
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
