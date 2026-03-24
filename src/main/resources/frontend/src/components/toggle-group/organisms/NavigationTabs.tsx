import React, { FC } from 'react';
import { ToggleGroup, ToggleOption } from '../molecules';
import styles from '../styles/ToggleGroup.module.css';

export interface NavigationTabsProps {
    /** Массив вкладок навигации */
    tabs: ToggleOption[];
    /** ID активной вкладки */
    activeTab: string;
    /** Обработчик изменения активной вкладки */
    onChange: (tabId: string) => void;
    /** Заголовок навигационной панели (опционально) */
    title?: React.ReactNode;
    /** Действия справа от вкладок (опционально) */
    actions?: React.ReactNode;
    /** Дополнительный className */
    className?: string;
    /** Вариант отображения */
    variant?: 'default' | 'pills' | 'underline';
}

/**
 * Организм: Навигационная панель с вкладками
 * 
 * Полноценный компонент навигации, объединяющий ToggleGroup
 * с опциональным заголовком и действиями. Идеально подходит
 * для страниц с таб-навигацией.
 * 
 * @example
 * const TEST_TABS = [
 *   { id: 'list', label: 'Тест-кейсы' },
 *   { id: 'runs', label: 'Тестовые прогоны' },
 *   { id: 'plans', label: 'Планы тестирования' },
 *   { id: 'reports', label: 'Отчёты' },
 *   { id: 'agents', label: 'AI Агенты' },
 * ];
 * 
 * <NavigationTabs
 *   tabs={TEST_TABS}
 *   activeTab={activeTab}
 *   onChange={handleTabChange}
 *   title={<Heading level={2}>Тестирование</Heading>}
 *   actions={<Button>Создать тест-кейс</Button>}
 * />
 */
export const NavigationTabs: FC<NavigationTabsProps> = ({
    tabs,
    activeTab,
    onChange,
    title,
    actions,
    className,
    variant = 'default',
}) => {
    return (
        <div className={`${styles.navigationTabs} ${className || ''}`}>
            {(title || actions) && (
                <div className={styles.navigationHeader}>
                    {title && (
                        <div className={styles.navigationTitle}>
                            {title}
                        </div>
                    )}
                    {actions && (
                        <div className={styles.navigationActions}>
                            {actions}
                        </div>
                    )}
                </div>
            )}
            <ToggleGroup
                options={tabs}
                activeOption={activeTab}
                onChange={onChange}
                variant={variant}
            />
        </div>
    );
};

export default NavigationTabs;