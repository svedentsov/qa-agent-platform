import { create } from 'zustand';
import { persist } from 'zustand/middleware';

/**
 * @typedef Theme
 * @description Определяет допустимые ключи для тем оформления.
 * Каждая строка соответствует одной из предопределенных цветовых палитр.
 */
export type Theme = 'default' | 'sunrise' | 'emerald' | 'impulse' | 'cobalt';

/**
 * @typedef ColorMode
 * @description Определяет цветовой режим: светлый или темный.
 */
export type ColorMode = 'light' | 'dark';

/**
 * @typedef Radius
 * @description Определяет радиус скругления элементов в rem.
 */
export type Radius = number;

/**
 * @typedef SidebarMode
 * @description Определяет режим отображения боковой панели.
 */
export type SidebarMode = 'default' | 'icon';

/**
 * @typedef ContentLayout
 * @description Определяет режим отображения основного контента.
 */
export type ContentLayout = 'full' | 'centered';

/**
 * @interface ThemeState
 * @description Определяет состояние и действия для глобального стора управления темой.
 */
interface ThemeState {
  theme: Theme;
  radius: Radius;
  colorMode: ColorMode;
  sidebarMode: SidebarMode;
  contentLayout: ContentLayout;
  setTheme: (theme: Theme) => void;
  setRadius: (radius: Radius) => void;
  setColorMode: (mode: ColorMode) => void;
  setSidebarMode: (mode: SidebarMode) => void;
  setContentLayout: (layout: ContentLayout) => void;
  reset: () => void;
}

/**
 * @constant initialState
 * @description Начальное состояние для стора темы.
 */
const initialState = {
    theme: 'default' as Theme,
    radius: 0.5 as Radius,
    colorMode: 'light' as ColorMode,
    sidebarMode: 'default' as SidebarMode,
    contentLayout: 'full' as ContentLayout,
};

/**
 * Глобальный стор Zustand для управления состоянием UI (тема, скругления, макет).
 * Сохраняет настройки пользователя в localStorage с помощью мидлвара `persist`.
 */
export const useThemeStore = create<ThemeState>()(
  persist(
    (set) => ({
      ...initialState,
      setTheme: (theme) => set({ theme }),
      setRadius: (radius) => set({ radius }),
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
