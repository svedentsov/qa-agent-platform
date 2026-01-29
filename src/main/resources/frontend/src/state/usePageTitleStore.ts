import { create } from 'zustand';
import { ReactNode } from 'react';

interface PageTitleState {
  title: string | null;
  toolbarComponent: ReactNode | null;

  setTitle: (title: string | null) => void;
  setToolbar: (component: ReactNode | null) => void;
}

export const usePageTitleStore = create<PageTitleState>((set) => ({
  title: null,
  toolbarComponent: null,
  setTitle: (title) => set({ title }),
  setToolbar: (component) => set({ toolbarComponent: component }),
}));
