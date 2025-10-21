import { useEffect } from 'react';
import { useThemeStore } from '../state/useThemeStore';
import { themes } from './themes';

/**
 * "Невидимый" компонент, который применяет выбранную тему к DOM.
 * Он подписывается на `useThemeStore` и при каждом изменении обновляет
 * CSS-переменные и классы на корневом элементе `<html>`.
 * @returns {null} Этот компонент ничего не рендерит.
 */
export const ThemeApplier = () => {
    const { theme, radius, colorMode, scale, sidebarMode, contentLayout } = useThemeStore();

    useEffect(() => {
        const root = document.documentElement;

        // Применяем цветовой режим (light/dark)
        root.classList.remove('light', 'dark');
        root.classList.add(colorMode);

        // Применяем палитру
        const basePalette = themes.default[colorMode];
        const themePalette = themes[theme]?.[colorMode] ?? {};

        const finalPalette = { ...basePalette, ...themePalette };

        for (const [key, value] of Object.entries(finalPalette)) {
            root.style.setProperty(key, value);
        }

        // Применяем радиус скругления
        root.style.setProperty('--radius', `${radius}rem`);

        // Применяем масштабирование
        root.style.fontSize = `${scale * 16}px`;

        // Применяем режим боковой панели
        root.classList.toggle('sidebar-collapsed', sidebarMode === 'icon');

        // Применяем режим макета контента
        root.classList.toggle('layout-centered', contentLayout === 'centered');
        root.classList.toggle('layout-full', contentLayout === 'full');


    }, [theme, radius, colorMode, scale, sidebarMode, contentLayout]);

    return null;
};
