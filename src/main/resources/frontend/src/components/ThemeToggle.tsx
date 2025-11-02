import React, { FC, useState, useRef, useEffect } from 'react';
import { Settings, Check, RotateCcw } from 'lucide-react';
import { useThemeStore, Theme, Radius, ColorMode, SidebarMode, ContentLayout, CornerRadiusShape } from '../state/useThemeStore';
import { useClickOutside } from '../hooks/useClickOutside';
import { themes } from './themes';
import { Popover } from './Popover';
import { Tooltip } from './Tooltip';
import { SidebarButton } from './SidebarButton';
import { useSuperellipse } from '../hooks/useSuperellipse';
import containerStyles from './SuperellipseContainer.module.css';
import styles from './ThemeToggle.module.css';

const RADII: { name: string; value: Radius }[] = [
    { name: 'Нет', value: 0 }, { name: 'SM', value: 0.3 }, { name: 'MD', value: 0.5 },
    { name: 'LG', value: 0.75 }, { name: 'XL', value: 1.0 },
];
const COLOR_MODES: { label: string; value: ColorMode }[] = [{ label: 'Светлый', value: 'light' }, { label: 'Темный', value: 'dark' }];
const SIDEBAR_MODES: { label: string; value: SidebarMode }[] = [{ label: 'Текст', value: 'default' }, { label: 'Иконки', value: 'icon' }];
const CONTENT_LAYOUTS: { label: string; value: ContentLayout }[] = [{ label: 'Полный', value: 'full' }, { label: 'Центр', value: 'centered' }];

interface ThemeToggleProps {
  isCollapsed: boolean;
}

/**
 * Внутренний компонент для группы кнопок, инкапсулирующий логику суперэллипса.
 */
const ButtonGroup: FC<{ children: React.ReactNode }> = ({ children }) => {
    const ref = useRef<HTMLDivElement>(null);
    useSuperellipse(ref);
    return <div ref={ref} className={`${styles.buttonGroup} ${containerStyles.container}`}>{children}</div>;
};

/**
 * Компонент-триггер, открывающий Popover с настройками темы.
 * @param {ThemeToggleProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const ThemeToggle: FC<ThemeToggleProps> = ({ isCollapsed }) => {
    const themeState = useThemeStore();
    const { setTheme, reset: resetTheme, cornerRadiusShape, setCornerRadiusShape } = themeState;

    const [isThemeListOpen, setIsThemeListOpen] = useState(false);
    const [isPopoverOpen, setIsPopoverOpen] = useState(false);
    const dropdownRef = useRef<HTMLDivElement>(null);
    const triggerRef = useRef<HTMLDivElement>(null);
    const themeListRef = useRef<HTMLDivElement>(null);
    const dropdownTriggerRef = useRef<HTMLButtonElement>(null);
    const resetButtonRef = useRef<HTMLButtonElement>(null);

    useSuperellipse(themeListRef);
    useSuperellipse(dropdownTriggerRef);
    useSuperellipse(resetButtonRef);

    useClickOutside(dropdownRef, () => {
        if (isThemeListOpen) setIsThemeListOpen(false);
    });

    useEffect(() => {
        const handleKeyDown = (e: KeyboardEvent) => {
            if (e.key === 'Escape') setIsPopoverOpen(false);
        };
        document.addEventListener('keydown', handleKeyDown);
        return () => document.removeEventListener('keydown', handleKeyDown);
    }, []);

    useEffect(() => {
        // Когда основной popover закрывается, сбрасываем состояние дочерних элементов
        if (!isPopoverOpen) {
            setIsThemeListOpen(false);
            // Сбрасываем предпросмотр темы, если он был активен
            handleThemePreview(null);
        }
    }, [isPopoverOpen]);

    const handleThemeSelect = (themeKey: Theme) => {
        setTheme(themeKey);
        setIsThemeListOpen(false);
    };

    const handleReset = () => {
        resetTheme();
    };

    const handleShapeToggle = () => {
        const newShape = cornerRadiusShape === 'superellipse' ? 'default' : 'superellipse';
        setCornerRadiusShape(newShape);
    };

    const handleRadiusPreview = (radius: Radius | null) => {
        const root = document.documentElement;
        if (radius !== null) {
            root.setAttribute('data-radius', String(radius));
        } else {
            root.setAttribute('data-radius', String(themeState.radius));
        }
    };

    const handleThemePreview = (theme: Theme | null) => {
        const root = document.documentElement;
        if (theme) {
            root.setAttribute('data-theme', theme);
        } else {
            root.setAttribute('data-theme', themeState.theme);
        }
    }

    const isSuperellipseActive = cornerRadiusShape === 'superellipse';

    const settingsConfig = {
        colorMode: { label: 'Режим', options: COLOR_MODES, setter: themeState.setColorMode },
        contentLayout: { label: 'Макет', options: CONTENT_LAYOUTS, setter: themeState.setContentLayout },
        sidebarMode: { label: 'Сайдбар', options: SIDEBAR_MODES, setter: themeState.setSidebarMode },
    };

    const triggerContent = (
        <div ref={triggerRef}>
            <SidebarButton
                icon={<Settings size={20} />}
                label="Настройки"
                isCollapsed={isCollapsed}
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
                             <button ref={resetButtonRef} onClick={handleReset} className={`${styles.resetButton} ${containerStyles.container}`}>
                                <RotateCcw size={14} />
                             </button>
                        </Tooltip>
                    </div>
                    <div className={styles.themeDropdown} ref={dropdownRef}>
                        <button ref={dropdownTriggerRef} className={`${styles.dropdownTrigger} ${containerStyles.container}`} onClick={() => setIsThemeListOpen(p => !p)}>
                             <span className={styles.optionColorDot} style={{ backgroundColor: themes[themeState.theme]?.previewColor }} />
                            <span className={styles.truncatedText}>{themes[themeState.theme]?.name}</span>
                        </button>
                        {isThemeListOpen && (
                            <div ref={themeListRef} className={`${styles.themeList} ${containerStyles.container}`} onMouseLeave={() => handleThemePreview(null)}>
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
                    <div className={styles.controlRow}>
                        <label className={styles.label}>Скругление</label>
                        <button
                            onClick={handleShapeToggle}
                            className={`${styles.textToggleButton} ${isSuperellipseActive ? styles.active : ''}`}
                        >
                            Superellipse
                        </button>
                    </div>
                    <ButtonGroup>
                        {RADII.map(option => (
                            <button
                                key={option.value}
                                onClick={() => themeState.setRadius(option.value)}
                                onMouseEnter={() => handleRadiusPreview(option.value)}
                                className={themeState.radius === option.value ? styles.active : ''}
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
                                >
                                    {option.name || option.label}
                                </button>
                            ))}
                        </ButtonGroup>
                    </div>
                ))}
            </div>
        </div>
    );

    return (
      <Tooltip content="Настройки" position={isCollapsed ? 'right' : 'top'}>
        <Popover
          trigger={triggerContent}
          isOpen={isPopoverOpen}
          onClose={() => setIsPopoverOpen(false)}
          triggerRef={triggerRef}
          position="top"
        >
          {popoverContent}
        </Popover>
      </Tooltip>
    );
};
