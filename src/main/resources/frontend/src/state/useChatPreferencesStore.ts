import { create } from 'zustand';
import { persist } from 'zustand/middleware';

export type ChatContentLayout = 'full' | 'centered';

interface ChatPreferencesState {
  contentLayout: ChatContentLayout;
  showGenerationMetrics: boolean;
  setContentLayout: (layout: ChatContentLayout) => void;
  toggleContentLayout: () => void;
  setShowGenerationMetrics: (show: boolean) => void;
  toggleGenerationMetrics: () => void;
}

const defaultPreferences = {
  contentLayout: 'full' as ChatContentLayout,
  showGenerationMetrics: true,
};

export const useChatPreferencesStore = create<ChatPreferencesState>()(
  persist(
    (set, get) => ({
      ...defaultPreferences,
      setContentLayout: (layout) => set({ contentLayout: layout }),
      toggleContentLayout: () => set({
        contentLayout: get().contentLayout === 'centered' ? 'full' : 'centered',
      }),
      setShowGenerationMetrics: (show) => set({ showGenerationMetrics: show }),
      toggleGenerationMetrics: () => set({
        showGenerationMetrics: !get().showGenerationMetrics,
      }),
    }),
    {
      name: 'chat-preferences-storage',
    }
  )
);
