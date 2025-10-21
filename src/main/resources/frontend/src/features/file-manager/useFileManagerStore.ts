import { create } from 'zustand';

/**
 * @interface FileManagerState
 * @description Определяет состояние и действия для страницы файлового менеджера.
 */
interface FileManagerState {
  searchTerm: string;
  setSearchTerm: (term: string) => void;
}

/**
 * Глобальный стор Zustand для управления состоянием UI страницы "Файловый менеджер".
 */
export const useFileManagerStore = create<FileManagerState>((set) => ({
  searchTerm: '',
  setSearchTerm: (term) => set({ searchTerm: term }),
}));
