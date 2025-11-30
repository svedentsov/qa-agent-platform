import React, { FC } from 'react';
import { Check, RotateCcw, Moon, Sun, LayoutTemplate, Monitor } from 'lucide-react';
import { useThemeStore, Theme, Radius, ColorMode, ContentLayout } from '../../../state/useThemeStore';
import { themes } from '../../../components/themes';
import styles from './UiSettings.module.css';

const RADII: { name: string; value: Radius }[] = [
    { name: '0', value: 0 },
    { name: 'SM', value: 0.3 },
    { name: 'MD', value: 0.5 },
    { name: 'LG', value: 0.75 },
    { name: 'XL', value: 1.0 },
];

export const UiSettings: FC = () => {
    const { theme, radius, colorMode, contentLayout, setTheme, setRadius, setColorMode, setContentLayout, reset } = useThemeStore();

    const handleRadiusPreview = (r: Radius | null) => {
        const root = document.documentElement;
        root.setAttribute('data-radius', String(r ?? radius));
    };

    const handleThemePreview = (t: Theme | null) => {
        const root = document.documentElement;
        root.setAttribute('data-theme', t ?? theme);
    };

    return (
        <div className={styles.container} onMouseLeave={() => { handleRadiusPreview(null); handleThemePreview(null); }}>

            {/* Секция: Цветовая тема */}
            <div className={styles.section}>
                <div className={styles.sectionHeader}>
                    <h3 className={styles.sectionTitle}>Цветовая схема</h3>
                    <button onClick={reset} className={styles.resetButton} title="Сбросить все настройки интерфейса">
                        <RotateCcw size={14} /> Сбросить
                    </button>
                </div>
                <div className={styles.themeGrid}>
                    {Object.entries(themes).map(([key, themeDef]) => (
                        <button
                            key={key}
                            className={`${styles.themeCard} ${theme === key ? styles.active : ''}`}
                            onClick={() => setTheme(key as Theme)}
                            onMouseEnter={() => handleThemePreview(key as Theme)}
                        >
                            <div
                                className={styles.colorPreview}
                                style={{ backgroundColor: themeDef.previewColor }}
                            />
                            <span className={styles.themeName}>{themeDef.name}</span>
                            {theme === key && <Check size={16} className={styles.activeIcon} />}
                        </button>
                    ))}
                </div>
            </div>

            {/* Секция: Режим (Светлый/Темный) */}
            <div className={styles.section}>
                <h3 className={styles.sectionTitle}>Режим</h3>
                <div className={styles.buttonGroup}>
                    <button
                        className={`${styles.groupButton} ${colorMode === 'light' ? styles.active : ''}`}
                        onClick={() => setColorMode('light')}
                    >
                        <Sun size={16} /> Светлый
                    </button>
                    <button
                        className={`${styles.groupButton} ${colorMode === 'dark' ? styles.active : ''}`}
                        onClick={() => setColorMode('dark')}
                    >
                        <Moon size={16} /> Темный
                    </button>
                </div>
            </div>

            {/* Секция: Скругление */}
            <div className={styles.section}>
                <h3 className={styles.sectionTitle}>Скругление углов</h3>
                <div className={styles.buttonGroup}>
                    {RADII.map(option => (
                        <button
                            key={option.value}
                            onClick={() => setRadius(option.value)}
                            onMouseEnter={() => handleRadiusPreview(option.value)}
                            className={`${styles.groupButton} ${radius === option.value ? styles.active : ''}`}
                        >
                            {option.name}
                        </button>
                    ))}
                </div>
            </div>

            {/* Секция: Макет */}
            <div className={styles.section}>
                <h3 className={styles.sectionTitle}>Ширина контента</h3>
                <div className={styles.buttonGroup}>
                    <button
                        className={`${styles.groupButton} ${contentLayout === 'full' ? styles.active : ''}`}
                        onClick={() => setContentLayout('full')}
                    >
                        <Monitor size={16} /> На всю ширину
                    </button>
                    <button
                        className={`${styles.groupButton} ${contentLayout === 'centered' ? styles.active : ''}`}
                        onClick={() => setContentLayout('centered')}
                    >
                        <LayoutTemplate size={16} /> По центру
                    </button>
                </div>
            </div>
        </div>
    );
};
