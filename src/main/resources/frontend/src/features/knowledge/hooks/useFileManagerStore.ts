import { create } from 'zustand';

/**
 * Единый стор для управления поиском и состоянием drag-and-drop.
 * Используется в FileManager и KnowledgeBase.
 */
interface FileManagerState {
  searchTerm: string;
  isDragging: boolean;
  setSearchTerm: (term: string) => void;
  setIsDragging: (isDragging: boolean) => void;
}

export const useFileManagerStore = create<FileManagerState>((set) => ({
  searchTerm: '',
  isDragging: false,
  setSearchTerm: (term) => set({ searchTerm: term }),
  setIsDragging: (isDragging) => set({ isDragging }),
}));
