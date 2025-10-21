import { create } from 'zustand';

/**
 * @interface ChatSidebarState
 * @description Определяет состояние и действия для UI боковой панели чата.
 */
interface ChatSidebarState {
  searchTerm: string;
  setSearchTerm: (term: string) => void;
}

/**
 * Глобальный стор Zustand для управления состоянием UI боковой панели чата.
 * Хранит состояние поискового запроса, делая его доступным для `Header` и `ChatSidebar`.
 */
export const useChatSidebarStore = create<ChatSidebarState>((set) => ({
  searchTerm: '',
  setSearchTerm: (term) => set({ searchTerm: term }),
}));
