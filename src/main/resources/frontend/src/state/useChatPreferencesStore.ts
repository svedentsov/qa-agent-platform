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

const readLegacyPreferences = () => {
  if (typeof window === 'undefined') {
    return defaultPreferences;
  }

  try {
    const rawThemeStorage = window.localStorage.getItem('ui-theme-storage');

    if (!rawThemeStorage) {
      return defaultPreferences;
    }

    const parsed = JSON.parse(rawThemeStorage);
    const state = parsed?.state ?? parsed;

    return {
      contentLayout: state?.contentLayout === 'centered' ? 'centered' as ChatContentLayout : defaultPreferences.contentLayout,
      showGenerationMetrics: typeof state?.showGenerationMetrics === 'boolean'
        ? state.showGenerationMetrics
        : defaultPreferences.showGenerationMetrics,
    };
  } catch {
    return defaultPreferences;
  }
};

export const useChatPreferencesStore = create<ChatPreferencesState>()(
  persist(
    (set, get) => ({
      ...readLegacyPreferences(),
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
