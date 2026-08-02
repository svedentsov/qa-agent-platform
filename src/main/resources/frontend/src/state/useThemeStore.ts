import { create } from 'zustand';
import { persist } from 'zustand/middleware';

export type Theme = 'default' | 'sunrise' | 'emerald' | 'impulse' | 'cobalt' | 'celestial' | 'industrial' | 'evolution';
export type ColorMode = 'light' | 'dark';
export type Radius = number;

interface ThemeState {
  theme: Theme;
  radius: Radius;
  colorMode: ColorMode;
  setTheme: (theme: Theme) => void;
  setRadius: (radius: Radius) => void;
  setColorMode: (mode: ColorMode) => void;
  reset: () => void;
}

const getPreferredColorMode = (): ColorMode => (
  typeof window !== 'undefined' &&
  typeof window.matchMedia === 'function' &&
  window.matchMedia('(prefers-color-scheme: dark)').matches
    ? 'dark'
    : 'light'
);

const createInitialState = () => ({
    theme: 'default' as Theme,
    radius: 0.5 as Radius,
    colorMode: getPreferredColorMode(),
});

const initialState = createInitialState();

export const useThemeStore = create<ThemeState>()(
  persist(
    (set) => ({
      ...initialState,
      setTheme: (theme) => set({ theme }),
      setRadius: (radius) => set({ radius }),
      setColorMode: (mode) => set({ colorMode: mode }),
      reset: () => set(createInitialState()),
    }),
    {
      name: 'ui-theme-storage',
    }
  )
);
