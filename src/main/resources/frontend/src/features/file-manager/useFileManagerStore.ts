import { create } from 'zustand';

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
