import { describe, expect, it } from 'vitest';
import { Message, ServerMessageDto } from '../types';
import { mergeTransientMessageState, transformMessageDtoToModel } from './useChatMessages';

describe('transformMessageDtoToModel', () => {
  it('keeps interaction mode from persisted chat history', () => {
    const dto: ServerMessageDto = {
      id: 'message-1',
      parentId: null,
      role: 'USER',
      content: 'Build a test strategy',
      createdAt: '2026-06-24T10:00:00.000Z',
      interactionMode: 'AGENT',
      runtimeStatus: 'TIMEOUT',
      branchId: 'branch-1',
      turnId: 'message-1',
    };

    expect(transformMessageDtoToModel(dto)).toMatchObject({
      id: 'message-1',
      type: 'user',
      text: 'Build a test strategy',
      interactionMode: 'AGENT',
      runtimeStatus: 'TIMEOUT',
      branchId: 'branch-1',
      turnId: 'message-1',
      isStreaming: false,
    });
  });

  it('normalizes zero fast-route stats from persisted chat history', () => {
    const dto: ServerMessageDto = {
      id: 'message-fast',
      parentId: null,
      role: 'ASSISTANT',
      content: 'Fast answer',
      createdAt: '2026-06-24T10:00:00.000Z',
      generationStats: {
        model: 'fast-indexed-extractive',
        totalTokens: 0,
        durationMs: 8,
        tokensPerSecond: 0,
        tokenMetricsApplicable: false,
      },
    };

    expect(transformMessageDtoToModel(dto).generationStats).toEqual({
      model: 'fast-indexed-extractive',
      totalTokens: null,
      durationMs: 8,
      tokensPerSecond: null,
      tokenMetricsApplicable: false,
    });
  });
});

describe('mergeTransientMessageState', () => {
  it('keeps local process details when refetched assistant message has a new server id', () => {
    const cachedMessages: Message[] = [
      {
        id: 'local-assistant',
        taskId: 'task-1',
        type: 'assistant',
        text: 'fast path answer',
        createdAt: '2026-06-24T10:00:01.000Z',
        interactionMode: 'AGENT',
        thinkingProcess: [
          { name: 'Поток событий агентского режима открыт', status: 'COMPLETED' },
        ],
        workflowTrace: [
          { event: 'workflow_completed', message: 'trace' },
        ],
      },
    ];
    const serverMessages: Message[] = [
      {
        id: 'server-assistant',
        taskId: 'task-1',
        type: 'assistant',
        text: 'fast path answer',
        createdAt: '2026-06-24T10:00:02.000Z',
        interactionMode: 'AGENT',
        workflowTrace: [],
      },
    ];

    expect(mergeTransientMessageState(serverMessages, cachedMessages)[0])
      .toMatchObject({
        id: 'server-assistant',
        thinkingProcess: [
          { name: 'Поток событий агентского режима открыт', status: 'COMPLETED' },
        ],
        workflowTrace: [
          { event: 'workflow_completed', message: 'trace' },
        ],
      });
  });

  it('keeps a terminal local cancellation until its canonical assistant projection arrives', () => {
    const cachedMessages: Message[] = [
      {
        id: 'client-turn-1',
        type: 'user',
        text: 'Investigate the regression',
        createdAt: '2026-07-18T10:00:00.000Z',
      },
      {
        id: 'local-assistant',
        parentId: 'client-turn-1',
        type: 'assistant',
        text: 'Generation stopped by the user.',
        createdAt: '2026-07-18T10:00:01.000Z',
        interactionMode: 'AGENT',
        runtimeStatus: 'CANCELLED',
        isStreaming: false,
      },
    ];
    const persistedUserOnly: Message[] = [{
      id: 'client-turn-1',
      type: 'user',
      text: 'Investigate the regression',
      createdAt: '2026-07-18T10:00:00.000Z',
    }];

    expect(mergeTransientMessageState(persistedUserOnly, cachedMessages))
      .toEqual([persistedUserOnly[0], cachedMessages[1]]);

    const canonicalAssistant: Message = {
      id: 'server-assistant',
      parentId: 'client-turn-1',
      type: 'assistant',
      text: 'Agent workflow stopped by the user.',
      createdAt: '2026-07-18T10:00:02.000Z',
      interactionMode: 'AGENT',
      runtimeStatus: 'CANCELLED',
      isStreaming: false,
    };
    expect(mergeTransientMessageState(
      [...persistedUserOnly, canonicalAssistant],
      cachedMessages,
    )).toEqual([persistedUserOnly[0], canonicalAssistant]);
  });
});
