import { create } from 'zustand';
import { AgentLevel } from '../../types';

/**
 * @interface AgentsPageState
 * @description Определяет состояние и действия для страницы управления агентами.
 */
interface AgentsPageState {
  searchTerm: string;
  levelFilter: AgentLevel | 'ALL';
  setSearchTerm: (term: string) => void;
  setLevelFilter: (level: AgentLevel | 'ALL') => void;
}

/**
 * Глобальный стор Zustand для управления состоянием UI страницы "Каталог агентов".
 * Хранит состояние фильтров и поискового запроса, делая его доступным
 * как для самой страницы, так и для панели инструментов в глобальном заголовке.
 */
export const useAgentsPageStore = create<AgentsPageState>((set) => ({
  searchTerm: '',
  levelFilter: 'ALL',
  setSearchTerm: (term) => set({ searchTerm: term }),
  setLevelFilter: (level) => set({ levelFilter: level }),
}));
