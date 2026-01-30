import { create } from 'zustand';
import { persist } from 'zustand/middleware';

interface SessionState {
  currentSessionId: string | null;
  lastActiveSessionId: string | null;
  setCurrentSessionId: (sessionId: string | null) => void;
  clearSession: (sessionId: string) => void;
}

export const useSessionStore = create<SessionState>()(
  persist(
    (set) => ({
      currentSessionId: null,
      lastActiveSessionId: null,

      setCurrentSessionId: (sessionId) => set((state) => ({
          currentSessionId: sessionId,
          lastActiveSessionId: sessionId ? sessionId : state.lastActiveSessionId
      })),

      clearSession: (sessionId) => set((state) => {
          const updates: Partial<SessionState> = {};
          if (state.currentSessionId === sessionId) updates.currentSessionId = null;
          if (state.lastActiveSessionId === sessionId) updates.lastActiveSessionId = null;
          return updates;
      }),
    }),
    {
      name: 'chat-session-storage',
      partialize: (state) => ({ lastActiveSessionId: state.lastActiveSessionId }),
    }
  )
);
