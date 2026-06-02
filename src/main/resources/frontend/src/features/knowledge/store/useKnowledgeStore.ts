import { create } from 'zustand';

interface KnowledgeState {
  selectedSpaceId: string | null;
  setSelectedSpaceId: (id: string | null) => void;

  itemSearchTerm: string;
  setItemSearchTerm: (term: string) => void;

  isDragging: boolean;
  setIsDragging: (isDragging: boolean) => void;
}

export const useKnowledgeStore = create<KnowledgeState>((set) => ({
  selectedSpaceId: null,
  setSelectedSpaceId: (id) => set({ selectedSpaceId: id }),

  itemSearchTerm: '',
  setItemSearchTerm: (term) => set({ itemSearchTerm: term }),

  isDragging: false,
  setIsDragging: (isDragging) => set({ isDragging }),
}));
