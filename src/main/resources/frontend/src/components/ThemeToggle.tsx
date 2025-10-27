import React, { FC, useState, useRef } from 'react';
import { Settings, Check } from 'lucide-react';
import { useThemeStore, Theme, Radius, Scale } from '../state/useThemeStore';
import { useClickOutside } from '../hooks/useClickOutside';
import { themes } from './themes';
import { Popover } from './Popover';
import { Tooltip } from './Tooltip'; // Импортируем Tooltip
import styles from './ThemeToggle.module.css';

const RADII: { name: string; value: Radius }[] = [
    { name: 'Нет', value: 0 }, { name: 'SM', value: 0.3 }, { name: 'MD', value: 0.5 },
    { name: 'LG', value: 0.75 }, { name: 'XL', value: 1.0 },
];

const SCALES: { label: string; value: Scale }[] = [
    { label: '75%', value: 0.875 },
    { label: '100%', value: 1.0 },
    { label: '125%', value: 1.125 },
];

interface ThemeToggleProps {
    isCollapsed: boolean;
}

/**
 * Компонент с иконкой "Шестеренка", открывающий Popover с настройками темы.
 * @returns {React.ReactElement}
 */
export const ThemeToggle: FC<ThemeToggleProps> = ({ isCollapsed }) => {
    const {
        theme, radius, colorMode, scale, sidebarMode, contentLayout,
        setTheme, setRadius, setColorMode, setScale, setSidebarMode, setContentLayout, reset
    } = useThemeStore();

    const [isThemeListOpen, setIsThemeListOpen] = useState(false);
    const dropdownRef = useRef<HTMLDivElement>(null);

    useClickOutside(dropdownRef, () => {
        if(isThemeListOpen) setIsThemeListOpen(false);
    });

    const handleThemeSelect = (themeKey: Theme) => {
        setTheme(themeKey);
        setIsThemeListOpen(false);
    };

    const currentThemeDef = themes[theme] || themes.default;

    const triggerButton = (
        <button className={styles.triggerButton} aria-label="Открыть настройки темы">
            <Settings size={20} />
        </button>
    );

    const trigger = isCollapsed
        ? <Tooltip content="Настройки темы" position="right">{triggerButton}</Tooltip>
        : triggerButton;

    return (
        <Popover trigger={trigger}>
            <div className={styles.menuContent}>
                <div className={`${styles.scrollableContent} customScrollbar`}>
                    <div className={styles.section}>
                        <label className={styles.label}>Цветовая схема</label>
                        <div className={styles.themeDropdown} ref={dropdownRef}>
                            <button className={styles.dropdownTrigger} onClick={() => setIsThemeListOpen(prev => !prev)}>
                                <span className={styles.optionColorDot} style={{ backgroundColor: currentThemeDef.previewColor }} />
                                <span className={styles.truncatedText}>{currentThemeDef.name}</span>
                            </button>
                            {isThemeListOpen && (
                                <div className={styles.themeList}>
                                    {Object.entries(themes).map(([key, themeDef]) => (
                                        <button
                                            key={key}
                                            className={`${styles.themeOption} ${theme === key ? styles.activeOption : ''}`}
                                            onClick={() => handleThemeSelect(key as Theme)}
                                        >
                                            <div className={styles.optionContent}>
                                                <span className={styles.optionColorDot} style={{ backgroundColor: themeDef.previewColor }}/>
                                                <span className={styles.truncatedText}>{themeDef.name}</span>
                                            </div>
                                            {theme === key && <Check size={16} />}
                                        </button>
                                    ))}
                                </div>
                            )}
                        </div>
                    </div>
                    <div className={styles.section}>
                        <label className={styles.label}>Масштаб</label>
                        <div className={styles.buttonGroup}>
                            {SCALES.map(option => (
                                <button key={option.label} onClick={() => setScale(option.value)} className={scale === option.value ? styles.active : ''}>
                                    {option.label}
                                </button>
                            ))}
                        </div>
                    </div>
                    <div className={styles.section}>
                        <label className={styles.label}>Радиус скругления</label>
                        <div className={styles.buttonGroup}>
                            {RADII.map(option => (
                                <button key={option.name} onClick={() => setRadius(option.value)} className={radius === option.value ? styles.active : ''}>
                                    {option.name}
                                </button>
                            ))}
                        </div>
                    </div>
                    <div className={styles.section}>
                        <label className={styles.label}>Режим</label>
                        <div className={styles.buttonGroup}>
                            <button onClick={() => setColorMode('light')} className={colorMode === 'light' ? styles.active : ''}>
                               Светлый
                            </button>
                             <button onClick={() => setColorMode('dark')} className={colorMode === 'dark' ? styles.active : ''}>
                               Темный
                            </button>
                        </div>
                    </div>
                     <div className={styles.section}>
                        <label className={styles.label}>Макет контента</label>
                        <div className={styles.buttonGroup}>
                            <button onClick={() => setContentLayout('full')} className={contentLayout === 'full' ? styles.active : ''}>
                               Полный
                            </button>
                             <button onClick={() => setContentLayout('centered')} className={contentLayout === 'centered' ? styles.active : ''}>
                               Центр
                            </button>
                        </div>
                    </div>
                     <div className={styles.section}>
                        <label className={styles.label}>Режим сайдбара</label>
                        <div className={styles.buttonGroup}>
                            <button onClick={() => setSidebarMode('default')} className={sidebarMode === 'default' ? styles.active : ''}>
                               По умолчанию
                            </button>
                             <button onClick={() => setSidebarMode('icon')} className={sidebarMode === 'icon' ? styles.active : ''}>
                               Иконки
                            </button>
                        </div>
                    </div>
                </div>
                <div className={styles.menuFooter}>
                     <button onClick={reset} className={styles.resetButton}>
                        Сбросить по умолчанию
                     </button>
                </div>
            </div>
        </Popover>
    );
};
