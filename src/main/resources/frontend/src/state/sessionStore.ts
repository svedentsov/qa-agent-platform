import { create } from 'zustand';
import { persist } from 'zustand/middleware';

/**
 * @interface SessionState
 * @description Определяет структуру состояния для отслеживания активной сессии чата.
 */
interface SessionState {
  /** @property {string | null} currentSessionId - ID активной в данный момент сессии чата (синхронизировано с URL). */
  currentSessionId: string | null;
  /** @property {string | null} lastActiveSessionId - ID последнего открытого чата (для восстановления при навигации). */
  lastActiveSessionId: string | null;

  /**
   * @function setCurrentSessionId
   * @description Устанавливает ID активной сессии.
   * @param {string | null} sessionId - ID сессии или null.
   */
  setCurrentSessionId: (sessionId: string | null) => void;

  /**
   * @function clearSession
   * @description Очищает данные о сессии (например, при удалении чата).
   */
  clearSession: (sessionId: string) => void;
}

/**
 * Глобальный стор Zustand для хранения ID текущей активной сессии.
 * Теперь использует `persist` для сохранения состояния между перезагрузками и навигацией.
 */
export const useSessionStore = create<SessionState>()(
  persist(
    (set, get) => ({
      currentSessionId: null,
      lastActiveSessionId: null,

      setCurrentSessionId: (sessionId) => set((state) => ({
          currentSessionId: sessionId,
          // Обновляем "последний активный", только если перешли в конкретный чат (не null)
          // Если sessionId === null (ушли из чата), оставляем старый lastActiveSessionId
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
      name: 'chat-session-storage', // Имя ключа в localStorage
      // Мы сохраняем только lastActiveSessionId, так как currentSessionId должен синхронизироваться с URL при загрузке
      partialize: (state) => ({ lastActiveSessionId: state.lastActiveSessionId }),
    }
  )
);
