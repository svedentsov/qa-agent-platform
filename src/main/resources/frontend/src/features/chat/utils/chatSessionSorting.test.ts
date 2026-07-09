import { describe, expect, it } from 'vitest';
import type { ChatSession } from '../types/chatTypes';
import { sortChatSessionsByActivity } from './chatSessionSorting';

const session = (sessionId: string, lastMessageTimestamp: string, pinned = false): ChatSession => ({
  sessionId,
  chatName: sessionId,
  lastMessageTimestamp,
  pinned,
});

describe('sortChatSessionsByActivity', () => {
  it('keeps pinned chats above regular chats and sorts each group by activity', () => {
    const sorted = sortChatSessionsByActivity([
      session('regular-newest', '2026-07-05T12:00:00.000Z'),
      session('pinned-oldest', '2026-07-01T12:00:00.000Z', true),
      session('pinned-newest', '2026-07-04T12:00:00.000Z', true),
      session('regular-oldest', '2026-07-02T12:00:00.000Z'),
    ]);

    expect(sorted.map(item => item.sessionId)).toEqual([
      'pinned-newest',
      'pinned-oldest',
      'regular-newest',
      'regular-oldest',
    ]);
  });
});
