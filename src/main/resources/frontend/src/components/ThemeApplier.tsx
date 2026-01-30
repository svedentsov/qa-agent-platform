import { useEffect } from 'react';
import { useThemeStore } from '../state/useThemeStore';
import { themes } from './themes';

export const ThemeApplier = () => {
    const { theme, radius, colorMode, contentLayout } = useThemeStore();

    useEffect(() => {
        const root = document.documentElement;
        const baseThemeDef = themes['default'];
        const currentThemeDef = themes[theme] || baseThemeDef;
        const basePalette = colorMode === 'dark' ? baseThemeDef.dark : baseThemeDef.light;
        const activePalette = colorMode === 'dark' ? currentThemeDef.dark : currentThemeDef.light;
        const finalPalette = { ...basePalette, ...activePalette };

        Object.entries(finalPalette).forEach(([property, value]) => {
            root.style.setProperty(property, value);
        });

        root.setAttribute('data-theme', theme);
        root.setAttribute('data-color-mode', colorMode);
        root.setAttribute('data-radius', radius.toString());
        root.classList.toggle('layout-centered', contentLayout === 'centered');
        root.classList.toggle('layout-full', contentLayout !== 'centered');

    }, [theme, radius, colorMode, contentLayout]);

    return null;
};
