import { useEffect } from 'react';
import { useThemeStore } from '../state/useThemeStore';
import { themes } from './themes';

/**
 * Компонент, который динамически применяет тему к приложению.
 * Реализует наследование: берет базовую палитру 'default' и накладывает на нее
 * переопределения из выбранной темы.
 */
export const ThemeApplier = () => {
    const { theme, radius, colorMode, contentLayout } = useThemeStore();

    useEffect(() => {
        const root = document.documentElement;

        // 1. Получаем базовую тему (Default), которая содержит все переменные (фон, текст и т.д.)
        const baseThemeDef = themes['default'];
        // 2. Получаем выбранную тему (которая может содержать только override цветов)
        const currentThemeDef = themes[theme] || baseThemeDef;

        // 3. Выбираем соответствующие палитры для текущего режима (Light/Dark)
        const basePalette = colorMode === 'dark' ? baseThemeDef.dark : baseThemeDef.light;
        const activePalette = colorMode === 'dark' ? currentThemeDef.dark : currentThemeDef.light;

        // 4. Сливаем палитры: база + переопределения
        const finalPalette = { ...basePalette, ...activePalette };

        // 5. Динамически применяем все CSS-переменные
        Object.entries(finalPalette).forEach(([property, value]) => {
            root.style.setProperty(property, value);
        });

        // 6. Устанавливаем data-атрибуты
        root.setAttribute('data-theme', theme);
        root.setAttribute('data-color-mode', colorMode);
        root.setAttribute('data-radius', radius.toString());

        // 7. Управляем классами макета
        root.classList.toggle('layout-centered', contentLayout === 'centered');
        root.classList.toggle('layout-full', contentLayout !== 'centered');

    }, [theme, radius, colorMode, contentLayout]);

    return null;
};
