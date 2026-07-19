import { beforeEach, describe, expect, it } from 'vitest';
import {
  PersistedAssistantStreamDescriptor,
  STREAM_DESCRIPTOR_STORAGE_KEY,
  useStreamingStore,
} from './streamingStore';

const descriptor = (): PersistedAssistantStreamDescriptor => ({
  version: 1,
  assistantMessageId: 'assistant-1',
  sessionId: 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',
  command: {
    query: 'resume safely',
    clientTurnId: 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb',
    history: [],
    interactionMode: 'AGENT',
  },
  lastAppliedEventId: null,
  lastAppliedSequence: null,
  expectedCorrelationId: 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb',
  terminal: false,
  updatedAt: '2026-07-11T10:00:00.000Z',
});

describe('streamingStore persisted descriptors', () => {
  beforeEach(() => {
    window.sessionStorage.clear();
    useStreamingStore.setState({
      activeStreams: new Map(),
      abortControllers: new Map(),
      streamDescriptors: new Map(),
    });
  });

  it('rehydrates a resumable cursor and command while keeping AbortController in memory only', () => {
    const current = descriptor();
    useStreamingStore.getState().startStream(current.assistantMessageId, current.sessionId, current);

    const persisted = window.sessionStorage.getItem(STREAM_DESCRIPTOR_STORAGE_KEY);
    expect(persisted).toContain('resume safely');
    expect(persisted).not.toContain('abortControllers');
    expect(useStreamingStore.getState().abortControllers.get('assistant-1')).toBeInstanceOf(AbortController);

    useStreamingStore.setState({
      activeStreams: new Map(),
      abortControllers: new Map(),
      streamDescriptors: new Map(),
    });
    useStreamingStore.getState().rehydrateStreamDescriptors();

    expect(useStreamingStore.getState().streamDescriptors.get('assistant-1')).toMatchObject({
      sessionId: current.sessionId,
      command: {
        query: 'resume safely',
        clientTurnId: current.command.clientTurnId,
      },
      lastAppliedEventId: null,
      terminal: false,
    });
    expect(useStreamingStore.getState().abortControllers).toEqual(new Map());
  });

  it('persists the cursor only with the canonical terminal outcome applied to the draft', () => {
    const current = descriptor();
    useStreamingStore.getState().startStream(current.assistantMessageId, current.sessionId, current);
    useStreamingStore.getState().markEventApplied('assistant-1', {
      eventId: 'dddddddd-dddd-4ddd-8ddd-000000000001',
      sequence: 0,
      runId: 'cccccccc-cccc-4ccc-8ccc-cccccccccccc',
      sessionId: current.sessionId,
      correlationId: current.expectedCorrelationId,
      eventType: 'completed',
      occurredAt: '2026-07-11T10:00:01.000Z',
      terminal: true,
    }, {
      id: 'assistant-1',
      type: 'assistant',
      text: 'done',
      createdAt: '2026-07-11T10:00:00.000Z',
      assistantOutcome: 'SUCCEEDED',
    });

    useStreamingStore.setState({streamDescriptors: new Map()});
    useStreamingStore.getState().rehydrateStreamDescriptors();

    expect(useStreamingStore.getState().streamDescriptors.get('assistant-1')).toMatchObject({
      lastAppliedEventId: 'dddddddd-dddd-4ddd-8ddd-000000000001',
      lastAppliedSequence: 0,
      terminal: true,
      terminalOutcome: 'SUCCEEDED',
      assistantDraft: {
        text: 'done',
        assistantOutcome: 'SUCCEEDED',
        isStreaming: false,
      },
    });
  });

  it('fails closed to an empty descriptor set when storage is malformed', () => {
    window.sessionStorage.setItem(STREAM_DESCRIPTOR_STORAGE_KEY, '{not-json');
    useStreamingStore.getState().rehydrateStreamDescriptors();
    expect(useStreamingStore.getState().streamDescriptors).toEqual(new Map());
  });
});
