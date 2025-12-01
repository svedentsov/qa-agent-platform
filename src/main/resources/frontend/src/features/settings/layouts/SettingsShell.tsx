import React, { FC, ReactNode, useMemo } from 'react';
import { LucideIcon } from 'lucide-react';
import styles from './SettingsShell.module.css';

export interface NavItemDef {
    id: string;
    label: string;
    icon: LucideIcon;
    category?: string;
    description?: string;
}

interface SettingsShellProps {
    navItems: NavItemDef[];
    activeTabId: string;
    onTabChange: (id: string) => void;
    pageTitle: string;
    pageDescription?: string;
    children: ReactNode;
}

/**
 * Компонент макета страницы настроек.
 */
export const SettingsShell: FC<SettingsShellProps> = ({
    navItems,
    activeTabId,
    onTabChange,
    pageTitle,
    pageDescription,
    children
}) => {
    // Мемоизируем группировку, чтобы избежать лишних вычислений при ререндере children
    const groupedNav = useMemo(() => {
        return navItems.reduce((acc, item) => {
            const category = item.category || 'General';
            if (!acc[category]) acc[category] = [];
            acc[category].push(item);
            return acc;
        }, {} as Record<string, NavItemDef[]>);
    }, [navItems]);

    return (
        <div className={styles.container}>
            <aside className={`${styles.sidebar} customScrollbar`}>
                {Object.entries(groupedNav).map(([category, items]) => (
                    <div key={category}>
                        <div className={styles.sectionTitle}>{category}</div>
                        {items.map(item => {
                            const Icon = item.icon;
                            return (
                                <button
                                    key={item.id}
                                    className={`${styles.navItem} ${activeTabId === item.id ? styles.active : ''}`}
                                    onClick={() => onTabChange(item.id)}
                                >
                                    <Icon size={18} />
                                    {item.label}
                                </button>
                            );
                        })}
                    </div>
                ))}
            </aside>

            <main className={`${styles.contentArea} customScrollbar`}>
                <div className={styles.contentWrapper}>
                    <div className={styles.pageHeader}>
                        <h1 className={styles.pageTitle}>{pageTitle}</h1>
                        {pageDescription && <p className={styles.pageDesc}>{pageDescription}</p>}
                    </div>
                    {children}
                </div>
            </main>
        </div>
    );
};
