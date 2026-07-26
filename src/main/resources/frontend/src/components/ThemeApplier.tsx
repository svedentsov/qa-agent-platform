import { useEffect } from 'react';
import { useThemeStore } from '../state/useThemeStore';

export const ThemeApplier = () => {
    const { theme, radius, colorMode } = useThemeStore();

    useEffect(() => {
        const root = document.documentElement;
        root.setAttribute('data-theme', theme);
        root.setAttribute('data-color-mode', colorMode);
        root.setAttribute('data-radius', radius.toString());
    }, [theme, radius, colorMode]);

    return null;
};
