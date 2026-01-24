import { create } from 'zustand';

/**
 * @interface IntegrationsState
 * @description Состояние страницы управления интеграциями.
 */
interface IntegrationsState {
  /** @param {string} searchTerm - Строка поиска для фильтрации таблицы. */
  searchTerm: string;
  /** @function setSearchTerm - Обновляет строку поиска. */
  setSearchTerm: (term: string) => void;
}

export const useIntegrationsStore = create<IntegrationsState>((set) => ({
  searchTerm: '',
  setSearchTerm: (term) => set({ searchTerm: term }),
}));
