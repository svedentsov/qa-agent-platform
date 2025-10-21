import { create } from 'zustand';
import { persist } from 'zustand/middleware';

/**
 * @typedef Theme
 * @description Определяет программные ключи для тем.
 */
export type Theme = 'default' | 'roseGarden' | 'lakeView' | 'sunsetGlow' | 'forestWhisper' | 'oceanBreeze';
/**
 * @typedef ColorMode
 * @description Определяет цветовой режим.
 */
export type ColorMode = 'light' | 'dark';
/**
 * @typedef Radius
 * @description Определяет радиус скругления элементов как числовое значение в rem.
 */
export type Radius = number;
/**
 * @typedef Scale
 * @description Определяет коэффициент масштабирования интерфейса.
 */
export type Scale = number;

/**
 * @typedef SidebarMode
 * @description Определяет режим отображения боковой панели.
 */
export type SidebarMode = 'default' | 'icon';

/**
 * @typedef ContentLayout
 * @description Определяет режим макета основного контента.
 */
export type ContentLayout = 'full' | 'centered';

/**
 * @interface ThemeState
 * @description Определяет состояние и действия для управления темой UI.
 */
interface ThemeState {
  theme: Theme;
  radius: Radius;
  colorMode: ColorMode;
  scale: Scale;
  sidebarMode: SidebarMode;
  contentLayout: ContentLayout;
  setTheme: (theme: Theme) => void;
  setRadius: (radius: Radius) => void;
  setColorMode: (mode: ColorMode) => void;
  setScale: (scale: Scale) => void;
  setSidebarMode: (mode: SidebarMode) => void;
  setContentLayout: (layout: ContentLayout) => void;
  reset: () => void;
}

const initialState = {
    theme: 'default' as Theme,
    radius: 0.5 as Radius,
    colorMode: 'light' as ColorMode,
    scale: 1.0 as Scale,
    sidebarMode: 'default' as SidebarMode,
    contentLayout: 'full' as ContentLayout,
};

/**
 * Глобальный стор Zustand для управления состоянием темы UI.
 * Сохраняет настройки в localStorage для персистентности.
 */
export const useThemeStore = create<ThemeState>()(
  persist(
    (set) => ({
      ...initialState,
      setTheme: (theme) => set({ theme }),
      setRadius: (radius) => set({ radius }),
      setColorMode: (mode) => set({ colorMode: mode }),
      setScale: (scale) => set({ scale }),
      setSidebarMode: (mode) => set({ sidebarMode: mode }),
      setContentLayout: (layout) => set({ contentLayout: layout }),
      reset: () => set(initialState),
    }),
    {
      name: 'ui-theme-storage', // Имя ключа в localStorage
    }
  )
);
