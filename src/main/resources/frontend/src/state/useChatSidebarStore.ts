import { create } from 'zustand';

interface ChatSidebarState {
  searchTerm: string;
  setSearchTerm: (term: string) => void;
}

export const useChatSidebarStore = create<ChatSidebarState>((set) => ({
  searchTerm: '',
  setSearchTerm: (term) => set({ searchTerm: term }),
}));
