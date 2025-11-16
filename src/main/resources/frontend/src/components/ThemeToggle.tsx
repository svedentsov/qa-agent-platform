import React, { FC, useState, useRef, useEffect } from 'react';
import { Settings, Check, RotateCcw } from 'lucide-react';
import { useThemeStore, Theme, Radius, ColorMode, SidebarMode, ContentLayout } from '../state/useThemeStore';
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
const SIDEBAR_MODES: { label: string; value: SidebarMode }[] = [{ label: 'Текст', value: 'default' }, { label: 'Иконки', value: 'icon' }];
const CONTENT_LAYOUTS: { label: string; value: ContentLayout }[] = [{ label: 'Полный', value: 'full' }, { label: 'Центр', value: 'centered' }];

/**
 * @interface ThemeToggleProps
 * @description Пропсы компонента переключения темы.
 * @param {boolean} isCollapsed - Флаг, указывающий, свернута ли боковая панель.
 */
interface ThemeToggleProps {
  isCollapsed: boolean;
}

/**
 * @description Внутренний компонент для группы кнопок.
 */
const ButtonGroup: FC<{ children: React.ReactNode }> = ({ children }) => {
    return <div className={styles.buttonGroup}>{children}</div>;
};

/**
 * Компонент-триггер, открывающий Popover с настройками темы.
 * Инкапсулирует логику управления состоянием предпросмотра и
 * применения стилей для всех элементов управления темой.
 * @param {ThemeToggleProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const ThemeToggle: FC<ThemeToggleProps> = ({ isCollapsed }) => {
    const themeState = useThemeStore();
    const { setTheme, reset: resetTheme, sidebarMode } = themeState;

    const [isThemeListOpen, setIsThemeListOpen] = useState(false);
    const [isPopoverOpen, setIsPopoverOpen] = useState(false);
    const dropdownRef = useRef<HTMLDivElement>(null);
    const triggerRef = useRef<HTMLDivElement>(null);

    useClickOutside(dropdownRef, () => {
        if (isThemeListOpen) setIsThemeListOpen(false);
    });

    useEffect(() => {
        if (!isPopoverOpen) {
            setIsThemeListOpen(false);
            handleThemePreview(null);
        }
    }, [isPopoverOpen, themeState.theme]);

    /**
     * Эффект для автоматического закрытия Popover при изменении режима боковой панели.
     * Это предотвращает "прыжок" элемента UI.
     */
    useEffect(() => {
        if (isPopoverOpen) {
            setIsPopoverOpen(false);
        }
    // eslint-disable-next-line react-hooks/exhaustive-deps
    }, [sidebarMode]);


    const handleThemeSelect = (themeKey: Theme) => {
        setTheme(themeKey);
        setIsThemeListOpen(false);
    };

    const handleRadiusPreview = (radius: Radius | null) => {
        const root = document.documentElement;
        root.setAttribute('data-radius', String(radius ?? themeState.radius));
    };

    const handleThemePreview = (theme: Theme | null) => {
        const root = document.documentElement;
        root.setAttribute('data-theme', theme ?? themeState.theme);
    };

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
      <Tooltip content="Настройки" position={isCollapsed ? 'right' : 'top'}>
        <Popover
          trigger={triggerContent}
          isOpen={isPopoverOpen}
          onClose={() => setIsPopoverOpen(false)}
          triggerRef={triggerRef}
          position={isCollapsed ? 'right' : 'top'}
        >
          {popoverContent}
        </Popover>
      </Tooltip>
    );
};
