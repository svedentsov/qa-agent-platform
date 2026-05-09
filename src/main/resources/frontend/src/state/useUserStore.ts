import { create } from 'zustand';

export interface UserProfile {
  id: string;
  name: string;
  email: string;
  initials: string;
  avatarUrl?: string;
  roles?: string[];
  permissions?: string[];
}

interface UserState {
  user: UserProfile | null;
  isAuthenticated: boolean;
  login: () => void;
  logout: () => void;
}

const MOCK_USER: UserProfile = {
  id: '1',
  name: 'Сведенцов Игорь',
  email: 'svedentsov@gmail.com',
  initials: 'СИ'
};

export const useUserStore = create<UserState>((set) => ({
  user: MOCK_USER,
  isAuthenticated: true,
  login: () => set({ user: MOCK_USER, isAuthenticated: true }),
  logout: () => set({ user: null, isAuthenticated: false }),
}));
