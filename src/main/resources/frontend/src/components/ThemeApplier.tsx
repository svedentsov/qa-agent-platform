import { useEffect } from 'react';
import { useThemeStore } from '../state/useThemeStore';
import { themes } from './themes';

/**
 * Компонент, который динамически применяет тему к приложению.
 */
export const ThemeApplier = () => {
    const { theme, radius, colorMode, contentLayout } = useThemeStore(); // sidebarMode удален

    useEffect(() => {
        const root = document.documentElement;

        // 1. Получаем определение текущей темы
        const currentThemeDef = themes[theme] || themes['default'];

        // 2. Выбираем палитру (светлая или темная)
        const palette = colorMode === 'dark' ? currentThemeDef.dark : currentThemeDef.light;

        // 3. Динамически применяем все CSS-переменные из палитры
        Object.entries(palette).forEach(([property, value]) => {
            root.style.setProperty(property, value);
        });

        // 4. Устанавливаем data-атрибуты для CSS-селекторов
        root.setAttribute('data-theme', theme);
        root.setAttribute('data-color-mode', colorMode);
        root.setAttribute('data-radius', radius.toString());

        // 5. Управляем классами макета
        // Удалено управление классом sidebar-collapsed
        root.classList.toggle('layout-centered', contentLayout === 'centered');
        root.classList.toggle('layout-full', contentLayout !== 'centered');

    }, [theme, radius, colorMode, contentLayout]);

    return null;
};
