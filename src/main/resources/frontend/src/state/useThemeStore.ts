import { create } from 'zustand';
import { persist } from 'zustand/middleware';

export type Theme = 'default' | 'roseGarden' | 'lakeView' | 'sunsetGlow' | 'forestWhisper' | 'oceanBreeze';
export type ColorMode = 'light' | 'dark';
export type Radius = number;
export type CornerRadiusShape = 'default' | 'superellipse'; // Форма угла
export type SidebarMode = 'default' | 'icon';
export type ContentLayout = 'full' | 'centered';

interface ThemeState {
  theme: Theme;
  radius: Radius; // Отвечает за ВЕЛИЧИНУ скругления
  cornerRadiusShape: CornerRadiusShape; // Отвечает за ФОРМУ скругления
  colorMode: ColorMode;
  sidebarMode: SidebarMode;
  contentLayout: ContentLayout;
  setTheme: (theme: Theme) => void;
  setRadius: (radius: Radius) => void;
  setCornerRadiusShape: (shape: CornerRadiusShape) => void;
  setColorMode: (mode: ColorMode) => void;
  setSidebarMode: (mode: SidebarMode) => void;
  setContentLayout: (layout: ContentLayout) => void;
  reset: () => void;
}

const initialState = {
    theme: 'default' as Theme,
    radius: 0.5 as Radius,
    cornerRadiusShape: 'default' as CornerRadiusShape,
    colorMode: 'light' as ColorMode,
    sidebarMode: 'default' as SidebarMode,
    contentLayout: 'full' as ContentLayout,
};

export const useThemeStore = create<ThemeState>()(
  persist(
    (set) => ({
      ...initialState,
      setTheme: (theme) => set({ theme }),
      setRadius: (radius) => set({ radius }),
      setCornerRadiusShape: (shape) => set({ cornerRadiusShape: shape }),
      setColorMode: (mode) => set({ colorMode: mode }),
      setSidebarMode: (mode) => set({ sidebarMode: mode }),
      setContentLayout: (layout) => set({ contentLayout: layout }),
      reset: () => set(initialState),
    }),
    {
      name: 'ui-theme-storage',
    }
  )
);
