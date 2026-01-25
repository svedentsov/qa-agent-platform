import React, { FC } from 'react';
import { RotateCcw, Moon, Sun, LayoutTemplate, Monitor, Eye, EyeOff } from 'lucide-react'; // Добавил иконки Eye
import { useThemeStore, Theme, Radius } from '../../../state/useThemeStore';
import { themes } from '../../../components/themes';
import { ToggleGroup } from '../composites/ToggleGroup';
import styles from './UiSettingsPanel.module.css';

const RADII_OPTIONS = [
    { value: 0, label: '0' },
    { value: 0.3, label: 'SM' },
    { value: 0.5, label: 'MD' },
    { value: 0.75, label: 'LG' },
    { value: 1.0, label: 'XL' },
];

const MODE_OPTIONS = [
    { value: 'light', label: 'Светлый', icon: <Sun size={16} /> },
    { value: 'dark', label: 'Темный', icon: <Moon size={16} /> },
];

const LAYOUT_OPTIONS = [
    { value: 'full', label: 'На всю ширину', icon: <Monitor size={16} /> },
    { value: 'centered', label: 'По центру', icon: <LayoutTemplate size={16} /> },
];

const METRICS_OPTIONS = [
    { value: true, label: 'Показывать', icon: <Eye size={16} /> },
    { value: false, label: 'Скрывать', icon: <EyeOff size={16} /> },
];

export const UiSettingsPanel: FC = () => {
    const {
        theme, radius, colorMode, contentLayout, showGenerationMetrics,
        setTheme, setRadius, setColorMode, setContentLayout, setShowGenerationMetrics,
        reset
    } = useThemeStore();

    const handlePreview = (attr: string, val: string | number | null) => {
        const root = document.documentElement;
        if (val !== null) {
            root.setAttribute(attr, String(val));
        } else {
            // Restore current
            if (attr === 'data-theme') root.setAttribute(attr, theme);
            if (attr === 'data-radius') root.setAttribute(attr, String(radius));
        }
    };

    return (
        <div className={styles.container}>
            <div className={styles.section}>
                <div className={styles.sectionHeader}>
                    <h3 className={styles.sectionTitle}>Цветовая схема</h3>
                    <button onClick={reset} style={{background:'none', border:'none', cursor:'pointer', color:'hsl(var(--muted-foreground))', display:'flex', alignItems:'center', gap:'0.5rem', fontSize:'0.85rem'}}>
                        <RotateCcw size={14} /> Сбросить
                    </button>
                </div>
                <div className={styles.themeGrid}>
                    {Object.entries(themes).map(([key, themeDef]) => (
                        <button
                            key={key}
                            className={`${styles.themeCard} ${theme === key ? styles.active : ''}`}
                            onClick={() => setTheme(key as Theme)}
                            onMouseEnter={() => handlePreview('data-theme', key)}
                            onMouseLeave={() => handlePreview('data-theme', null)}
                        >
                            <div className={styles.colorPreview} style={{ backgroundColor: themeDef.previewColor }} />
                            <span className={styles.themeName}>{themeDef.name}</span>
                        </button>
                    ))}
                </div>
            </div>

            <div className={styles.section}>
                <h3 className={styles.sectionTitle}>Режим</h3>
                <ToggleGroup options={MODE_OPTIONS} value={colorMode} onChange={(v) => setColorMode(v as any)} />
            </div>

            <div className={styles.section}>
                <h3 className={styles.sectionTitle}>Скругление</h3>
                <div onMouseLeave={() => handlePreview('data-radius', null)}>
                    <div className={styles.radiusGroup}>
                         {RADII_OPTIONS.map(opt => (
                             <button
                                 key={opt.value}
                                 className={`${styles.radiusButton} ${radius === opt.value ? styles.active : ''}`}
                                 onClick={() => setRadius(opt.value as Radius)}
                                 onMouseEnter={() => handlePreview('data-radius', opt.value)}
                             >
                                 {opt.label}
                             </button>
                         ))}
                    </div>
                </div>
            </div>

             <div className={styles.section}>
                <h3 className={styles.sectionTitle}>Макет</h3>
                <ToggleGroup options={LAYOUT_OPTIONS} value={contentLayout} onChange={(v) => setContentLayout(v as any)} />
            </div>

            {/* --- НОВАЯ СЕКЦИЯ: МЕТРИКИ --- */}
            <div className={styles.section}>
                <h3 className={styles.sectionTitle}>Метрики генерации</h3>
                <p style={{ fontSize: '0.8rem', color: 'hsl(var(--muted-foreground))', margin: '0 0 0.5rem 0' }}>
                    Отображать время выполнения, скорость (токены/сек) и название модели под сообщениями.
                </p>
                <ToggleGroup
                    options={METRICS_OPTIONS}
                    value={showGenerationMetrics}
                    onChange={(v) => setShowGenerationMetrics(v as boolean)}
                />
            </div>
        </div>
    );
};
