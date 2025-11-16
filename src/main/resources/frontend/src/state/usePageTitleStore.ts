import { create } from 'zustand';

/**
 * @interface PageTitleState
 * @description Определяет состояние и действия для управления заголовком страницы.
 */
interface PageTitleState {
  /** @property {string | null} title - Текущий заголовок страницы. */
  title: string | null;
  /**
   * @function setTitle
   * @description Устанавливает новый заголовок страницы.
   * @param {string | null} title - Новый заголовок или null для его скрытия.
   */
  setTitle: (title: string | null) => void;
}

/**
 * Глобальный стор Zustand для динамического управления заголовком страницы.
 * Является единым источником правды для компонента Header.
 */
export const usePageTitleStore = create<PageTitleState>((set) => ({
  title: null,
  setTitle: (title) => set({ title }),
}));
