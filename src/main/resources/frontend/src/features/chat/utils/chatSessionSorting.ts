import type { ChatSession } from '../types/chatTypes';

const getTimestampTime = (timestamp?: string): number => {
  if (!timestamp) {
    return 0;
  }

  const time = Date.parse(timestamp);
  return Number.isFinite(time) ? time : 0;
};

export const sortChatSessionsByActivity = (sessions: ChatSession[]): ChatSession[] => (
  sessions
    .map((session, index) => ({
      session,
      index,
      activityTime: getTimestampTime(session.lastMessageTimestamp),
      pinned: Boolean(session.pinned),
    }))
    .sort((left, right) => {
      if (left.pinned !== right.pinned) {
        return right.pinned ? 1 : -1;
      }

      const activityDiff = right.activityTime - left.activityTime;
      return activityDiff === 0 ? left.index - right.index : activityDiff;
    })
    .map(({ session }) => session)
);
