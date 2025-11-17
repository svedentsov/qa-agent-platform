import { create } from 'zustand';

/**
 * @interface ScrollPositionState
 * @description Определяет состояние и действия для хранения позиций прокрутки чатов.
 */
interface ScrollPositionState {
  /** Карта, где ключ - ID сессии, а значение - позиция прокрутки (scrollTop). */
  positions: Map<string, number>;
  /**
   * @function setScrollPosition
   * @description Сохраняет позицию прокрутки для указанной сессии.
   * @param {string} sessionId - ID сессии.
   * @param {number} position - Значение scrollTop.
   */
  setScrollPosition: (sessionId: string, position: number) => void;
  /**
   * @function getScrollPosition
   * @description Возвращает сохраненную позицию прокрутки для сессии.
   * @param {string} sessionId - ID сессии.
   * @returns {number | undefined}
   */
  getScrollPosition: (sessionId: string) => number | undefined;
}

/**
 * Глобальный стор Zustand для хранения позиций прокрутки для каждой сессии чата.
 * Это состояние является эфемерным и сбрасывается при перезагрузке страницы.
 */
export const useScrollPositionStore = create<ScrollPositionState>((set, get) => ({
  positions: new Map(),

  setScrollPosition: (sessionId, position) => set(state => {
    const newPositions = new Map(state.positions);
    newPositions.set(sessionId, position);
    return { positions: newPositions };
  }),

  getScrollPosition: (sessionId) => {
    return get().positions.get(sessionId);
  },
}));
