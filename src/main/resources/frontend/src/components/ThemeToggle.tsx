import React, { FC, useState, useRef, useEffect } from 'react';
import { Settings, Check, RotateCcw } from 'lucide-react';
import { useThemeStore, Theme, Radius, ColorMode, ContentLayout } from '../state/useThemeStore';
import { useClickOutside } from '../hooks/useClickOutside';
import { themes } from './themes';
import { Popover } from './Popover';
import { Tooltip } from './Tooltip';
import { SidebarButton } from './SidebarButton';
import styles from './ThemeToggle.module.css';

const RADII: { name: string; value: Radius }[] = [
    { name: 'Нет', value: 0 }, { name: 'SM', value: 0.3 }, { name: 'MD', value: 0.5 },
    { name: 'LG', value: 0.75 }, { name: 'XL', value: 1.0 },
];
const COLOR_MODES: { label: string; value: ColorMode }[] = [{ label: 'Светлый', value: 'light' }, { label: 'Темный', value: 'dark' }];
const CONTENT_LAYOUTS: { label: string; value: ContentLayout }[] = [{ label: 'Полный', value: 'full' }, { label: 'Центр', value: 'centered' }];

/**
 * @description Внутренний компонент для группы кнопок.
 */
const ButtonGroup: FC<{ children: React.ReactNode }> = ({ children }) => {
    return <div className={styles.buttonGroup}>{children}</div>;
};

/**
 * Компонент-триггер, открывающий Popover с настройками темы.
 * @returns {React.ReactElement}
 */
export const ThemeToggle: FC = () => {
    const themeState = useThemeStore();
    const { setTheme, reset: resetTheme } = themeState;

    const [isThemeListOpen, setIsThemeListOpen] = useState(false);
    const [isPopoverOpen, setIsPopoverOpen] = useState(false);
    const dropdownRef = useRef<HTMLDivElement>(null);
    const triggerRef = useRef<HTMLDivElement>(null);

    useClickOutside(dropdownRef, () => {
        if (isThemeListOpen) setIsThemeListOpen(false);
    });

    // Сброс предпросмотра при закрытии поповера или изменении реальной темы
    useEffect(() => {
        if (!isPopoverOpen) {
            setIsThemeListOpen(false);
            handleThemePreview(null);
        }
    }, [isPopoverOpen, themeState.theme]);

    const handleThemeSelect = (themeKey: Theme) => {
        setTheme(themeKey);
        setIsThemeListOpen(false);
    };

    const handleRadiusPreview = (radius: Radius | null) => {
        const root = document.documentElement;
        root.setAttribute('data-radius', String(radius ?? themeState.radius));
    };

    /**
     * Применяет стили темы "на лету" без сохранения в стор.
     * Если theme === null, возвращает стили текущей выбранной темы.
     */
    const handleThemePreview = (previewTheme: Theme | null) => {
        const root = document.documentElement;

        // Определяем целевую тему (предпросмотр или текущая)
        const targetThemeKey = previewTheme ?? themeState.theme;

        // 1. Базовая тема (Default)
        const baseThemeDef = themes['default'];
        // 2. Целевая тема (может быть override)
        const targetThemeDef = themes[targetThemeKey] || baseThemeDef;

        // 3. Определяем палитры
        const isDark = themeState.colorMode === 'dark';
        const basePalette = isDark ? baseThemeDef.dark : baseThemeDef.light;
        const targetPalette = isDark ? targetThemeDef.dark : targetThemeDef.light;

        // 4. Сливаем: база + переопределения
        const finalPalette = { ...basePalette, ...targetPalette };

        // Применяем CSS переменные
        Object.entries(finalPalette).forEach(([property, value]) => {
            root.style.setProperty(property, value);
        });

        // Обновляем атрибут
        root.setAttribute('data-theme', targetThemeKey);
    };

    const settingsConfig = {
        colorMode: { label: 'Режим', options: COLOR_MODES, setter: themeState.setColorMode },
        contentLayout: { label: 'Макет', options: CONTENT_LAYOUTS, setter: themeState.setContentLayout },
    };

    const triggerContent = (
        <div ref={triggerRef}>
            <SidebarButton
                icon={<Settings size={20} />}
                label="Настройки"
                aria-label="Настройки темы"
                onClick={() => setIsPopoverOpen(p => !p)}
            />
        </div>
    );

    const popoverContent = (
      <div className={styles.menuContent}>
            <div className={styles.scrollableContent} onMouseLeave={() => handleRadiusPreview(null)}>
                <div className={styles.section}>
                    <div className={styles.labelGroup}>
                        <label className={styles.label}>Цветовая схема</label>
                        <Tooltip content="Сбросить по умолчанию" position="top">
                             <button onClick={resetTheme} className={styles.resetButton} aria-label="Сбросить настройки темы">
                                <RotateCcw size={14} />
                             </button>
                        </Tooltip>
                    </div>
                    <div className={styles.themeDropdown} ref={dropdownRef}>
                        <button className={styles.dropdownTrigger} onClick={() => setIsThemeListOpen(p => !p)} aria-haspopup="true" aria-expanded={isThemeListOpen}>
                             <span className={styles.optionColorDot} style={{ backgroundColor: themes[themeState.theme]?.previewColor }} />
                            <span className={styles.truncatedText}>{themes[themeState.theme]?.name}</span>
                        </button>
                        {isThemeListOpen && (
                            <div className={styles.themeList} onMouseLeave={() => handleThemePreview(null)}>
                                {Object.entries(themes).map(([key, themeDef]) => (
                                    <button
                                        key={key}
                                        className={`${styles.themeOption} ${themeState.theme === key ? styles.activeOption : ''}`}
                                        onClick={() => handleThemeSelect(key as Theme)}
                                        onMouseEnter={() => handleThemePreview(key as Theme)}
                                    >
                                        <div className={styles.optionContent}>
                                            <span className={styles.optionColorDot} style={{ backgroundColor: themeDef.previewColor }}/>
                                            <span className={styles.truncatedText}>{themeDef.name}</span>
                                        </div>
                                        {themeState.theme === key && <Check size={16} />}
                                    </button>
                                ))}
                            </div>
                        )}
                    </div>
                </div>

                <div className={styles.section}>
                    <label className={styles.label}>Скругление</label>
                    <ButtonGroup>
                        {RADII.map(option => (
                            <button
                                key={option.value}
                                onClick={() => themeState.setRadius(option.value)}
                                onMouseEnter={() => handleRadiusPreview(option.value)}
                                className={themeState.radius === option.value ? styles.active : ''}
                                aria-label={`Скругление ${option.name}`}
                                aria-pressed={themeState.radius === option.value}
                            >
                                {option.name}
                            </button>
                        ))}
                    </ButtonGroup>
                </div>

                {Object.entries(settingsConfig).map(([key, config]) => (
                    <div className={styles.section} key={key}>
                        <label className={styles.label}>{config.label}</label>
                        <ButtonGroup>
                            {(config.options as any[]).map((option: any) => (
                                <button
                                    key={option.value}
                                    onClick={() => (config.setter as (v: any) => void)(option.value)}
                                    className={(themeState as any)[key] === option.value ? styles.active : ''}
                                    aria-label={`${config.label}: ${option.label || option.name}`}
                                    aria-pressed={(themeState as any)[key] === option.value}
                                >
                                    {option.label || option.name}
                                </button>
                            ))}
                        </ButtonGroup>
                    </div>
                ))}
            </div>
        </div>
    );

    return (
        <Popover
          trigger={triggerContent}
          isOpen={isPopoverOpen}
          onClose={() => setIsPopoverOpen(false)}
          triggerRef={triggerRef}
          position="right"
        >
          {popoverContent}
        </Popover>
    );
};
