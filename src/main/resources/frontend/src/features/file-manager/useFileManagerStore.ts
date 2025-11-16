import { create } from 'zustand';

/**
 * @interface FileManagerState
 * @description Определяет состояние и действия для страницы файлового менеджера.
 */
interface FileManagerState {
  searchTerm: string;
  isDragging: boolean; // Состояние перетаскивания файла над страницей
  setSearchTerm: (term: string) => void;
  setIsDragging: (isDragging: boolean) => void;
}

/**
 * Глобальный стор Zustand для управления состоянием UI страницы "Файловый менеджер".
 * Теперь также хранит состояние перетаскивания файла.
 */
export const useFileManagerStore = create<FileManagerState>((set) => ({
  searchTerm: '',
  isDragging: false,
  setSearchTerm: (term) => set({ searchTerm: term }),
  setIsDragging: (isDragging) => set({ isDragging }),
}));
