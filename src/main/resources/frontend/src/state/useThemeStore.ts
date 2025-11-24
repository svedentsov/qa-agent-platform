import { create } from 'zustand';
import { persist } from 'zustand/middleware';

/**
 * @typedef Theme
 * @description Определяет допустимые ключи для тем оформления.
 */
export type Theme = 'default' | 'sunrise' | 'emerald' | 'impulse' | 'cobalt' | 'celestial' | 'industrial' | 'evolution';

export type ColorMode = 'light' | 'dark';
export type Radius = number;
export type ContentLayout = 'full' | 'centered';

interface ThemeState {
  theme: Theme;
  radius: Radius;
  colorMode: ColorMode;
  contentLayout: ContentLayout;
  setTheme: (theme: Theme) => void;
  setRadius: (radius: Radius) => void;
  setColorMode: (mode: ColorMode) => void;
  setContentLayout: (layout: ContentLayout) => void;
  reset: () => void;
}

const initialState = {
    theme: 'default' as Theme,
    radius: 0.5 as Radius,
    colorMode: 'light' as ColorMode,
    contentLayout: 'full' as ContentLayout,
};

export const useThemeStore = create<ThemeState>()(
  persist(
    (set) => ({
      ...initialState,
      setTheme: (theme) => set({ theme }),
      setRadius: (radius) => set({ radius }),
      setColorMode: (mode) => set({ colorMode: mode }),
      setContentLayout: (layout) => set({ contentLayout: layout }),
      reset: () => set(initialState),
    }),
    {
      name: 'ui-theme-storage',
    }
  )
);
