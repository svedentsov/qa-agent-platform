import { useEffect } from 'react';
import { useThemeStore } from '../state/useThemeStore';

/**
 * "Невидимый" компонент, который декларативно применяет выбранную тему к DOM
 * путем установки data-атрибутов на корневом элементе `<html>`.
 * Вся логика стилизации инкапсулирована в CSS.
 * @returns {null} Этот компонент ничего не рендерит.
 */
export const ThemeApplier = () => {
    const { theme, radius, colorMode, sidebarMode, contentLayout, cornerRadiusShape } = useThemeStore();

    useEffect(() => {
        const root = document.documentElement;

        // Устанавливаем атрибуты, а не стили
        root.setAttribute('data-theme', theme);
        root.setAttribute('data-color-mode', colorMode);
        root.setAttribute('data-radius', radius.toString());
        root.setAttribute('data-corner-shape', cornerRadiusShape); // Новый атрибут

        // Используем классы для состояний макета
        root.classList.toggle('sidebar-collapsed', sidebarMode === 'icon');
        root.classList.toggle('layout-centered', contentLayout === 'centered');
        root.classList.toggle('layout-full', contentLayout !== 'centered');

    }, [theme, radius, colorMode, sidebarMode, contentLayout, cornerRadiusShape]);

    return null;
};
