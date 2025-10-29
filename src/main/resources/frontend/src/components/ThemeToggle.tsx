import React, { FC, useState, useRef, useEffect } from 'react';
import { Settings, Check, RotateCcw } from 'lucide-react';
import toast from 'react-hot-toast';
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
 * @description Пропсы для компонента ThemeToggle.
 */
interface ThemeToggleProps {
  /** @param {boolean} isCollapsed - Флаг, свернута ли боковая панель. */
  isCollapsed: boolean;
}

/**
 * @interface PreviewState
 * @description Определяет структуру локального состояния для предпросмотра.
 */
type PreviewState = Partial<Omit<ReturnType<typeof useThemeStore.getState>, 'reset'>>;

/**
 * Компонент-триггер, открывающий Popover с настройками темы.
 * @param {ThemeToggleProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const ThemeToggle: FC<ThemeToggleProps> = ({ isCollapsed }) => {
    const themeState = useThemeStore();
    const { setTheme, reset: resetTheme } = themeState;

    const [isThemeListOpen, setIsThemeListOpen] = useState(false);
    const [previews, setPreviews] = useState<PreviewState>({});
    const [isPopoverOpen, setIsPopoverOpen] = useState(false);
    const dropdownRef = useRef<HTMLDivElement>(null);
    const triggerRef = useRef<HTMLDivElement>(null);

    useClickOutside(dropdownRef, () => {
        if (isThemeListOpen) setIsThemeListOpen(false);
    });

    useEffect(() => {
        const root = document.documentElement;

        const applyThemeValue = <K extends keyof PreviewState>(key: K, value: NonNullable<PreviewState[K]>) => {
            const previewValue = previews[key];
            return previewValue !== undefined ? previewValue : value;
        };

        root.setAttribute('data-theme', applyThemeValue('theme', themeState.theme));
        root.setAttribute('data-color-mode', applyThemeValue('colorMode', themeState.colorMode));
        root.setAttribute('data-radius', String(applyThemeValue('radius', themeState.radius)));

        root.classList.toggle('sidebar-collapsed', applyThemeValue('sidebarMode', themeState.sidebarMode) === 'icon');
        root.classList.toggle('layout-centered', applyThemeValue('contentLayout', themeState.contentLayout) === 'centered');
        root.classList.toggle('layout-full', applyThemeValue('contentLayout', themeState.contentLayout) !== 'centered');
    }, [previews, themeState]);

    const handleThemeSelect = (themeKey: Theme) => {
        setTheme(themeKey);
        setPreviews(p => ({ ...p, theme: undefined }));
        setIsThemeListOpen(false);
    };

    const handleReset = () => {
        resetTheme();
        setPreviews({});
        toast.success('Настройки сброшены по умолчанию.');
    };

    const settingsConfig = {
        radius: { label: 'Скругление', options: RADII, setter: themeState.setRadius, hasPreview: true },
        colorMode: { label: 'Режим', options: COLOR_MODES, setter: themeState.setColorMode, hasPreview: false },
        contentLayout: { label: 'Макет', options: CONTENT_LAYOUTS, setter: themeState.setContentLayout, hasPreview: false },
        sidebarMode: { label: 'Сайдбар', options: SIDEBAR_MODES, setter: themeState.setSidebarMode, hasPreview: false },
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
            <div className={`${styles.scrollableContent} customScrollbar`} onMouseLeave={() => setPreviews({})}>
                <div className={styles.section}>
                    <div className={styles.labelGroup}>
                        <label className={styles.label}>Цветовая схема</label>
                        <Tooltip content="Сбросить по умолчанию" position="top">
                             <button onClick={handleReset} className={styles.resetButton}>
                                <RotateCcw size={14} />
                             </button>
                        </Tooltip>
                    </div>
                    <div className={styles.themeDropdown} ref={dropdownRef}>
                        <button className={styles.dropdownTrigger} onClick={() => setIsThemeListOpen(p => !p)}>
                             <span className={styles.optionColorDot} style={{ backgroundColor: themes[previews.theme || themeState.theme]?.previewColor }} />
                            <span className={styles.truncatedText}>{themes[previews.theme || themeState.theme]?.name}</span>
                        </button>
                        {isThemeListOpen && (
                            <div className={styles.themeList} onMouseLeave={() => setPreviews(p => ({ ...p, theme: undefined }))}>
                                {Object.entries(themes).map(([key, themeDef]) => (
                                    <button
                                        key={key}
                                        className={`${styles.themeOption} ${themeState.theme === key ? styles.activeOption : ''}`}
                                        onClick={() => handleThemeSelect(key as Theme)}
                                        onMouseEnter={() => setPreviews(p => ({ ...p, theme: key as Theme }))}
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
                {Object.entries(settingsConfig).map(([key, config]) => (
                    <div className={styles.section} key={key}>
                        <label className={styles.label}>{config.label}</label>
                        <div
                            className={styles.buttonGroup}
                            onMouseLeave={config.hasPreview ? () => setPreviews(p => ({ ...p, [key]: undefined })) : undefined}
                        >
                            {(config.options as any[]).map((option: any) => (
                                <button
                                    key={option.value}
                                    onClick={() => (config.setter as (v: any) => void)(option.value)}
                                    onMouseEnter={config.hasPreview ? () => setPreviews(p => ({ ...p, [key]: option.value })) : undefined}
                                    className={(themeState as any)[key] === option.value ? styles.active : ''}
                                >
                                    {option.name || option.label}
                                </button>
                            ))}
                        </div>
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
