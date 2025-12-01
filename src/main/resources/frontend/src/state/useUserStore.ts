import { create } from 'zustand';

/**
 * Интерфейс пользователя системы.
 */
export interface UserProfile {
  id: string;
  name: string;
  email: string;
  initials: string;
  avatarUrl?: string;
}

interface UserState {
  user: UserProfile | null;
  isAuthenticated: boolean;

  /** Метод для входа (заглушка). */
  login: () => void;
  /** Метод для выхода. */
  logout: () => void;
}

// Моковые данные для демонстрации
const MOCK_USER: UserProfile = {
  id: '1',
  name: 'Admin User',
  email: 'admin@ragollama.com',
  initials: 'AD'
};

/**
 * Глобальный стор для управления сессией пользователя.
 */
export const useUserStore = create<UserState>((set) => ({
  user: MOCK_USER,
  isAuthenticated: true,

  login: () => set({ user: MOCK_USER, isAuthenticated: true }),
  logout: () => set({ user: null, isAuthenticated: false }),
}));
