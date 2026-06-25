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
    };

    expect(transformMessageDtoToModel(dto)).toMatchObject({
      id: 'message-1',
      type: 'user',
      text: 'Build a test strategy',
      interactionMode: 'AGENT',
      isStreaming: false,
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
          { name: 'SSE-поток агентского режима открыт', status: 'COMPLETED' },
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
          { name: 'SSE-поток агентского режима открыт', status: 'COMPLETED' },
        ],
        workflowTrace: [
          { event: 'workflow_completed', message: 'trace' },
        ],
      });
  });
});
