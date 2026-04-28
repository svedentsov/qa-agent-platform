import React, { FC, useEffect, useState } from 'react';
import { Bot, PanelLeftClose, PanelLeftOpen } from 'lucide-react';
import { useRouter } from '../hooks/useRouter';
import { useSidebarStore, syncSidebarClass } from '../state/useSidebarStore';
import styles from './SidebarHeader.module.css';

export const SidebarHeader: FC = () => {
    const { navigate } = useRouter();
    const { isCollapsed, toggle } = useSidebarStore();
    const [isHovered, setIsHovered] = useState(false);

    // Синхронизируем CSS-класс при изменении состояния и при загрузке
    useEffect(() => {
        syncSidebarClass(isCollapsed);
    }, [isCollapsed]);

    const handleLogoClick = (e: React.MouseEvent) => {
        e.preventDefault();
        e.stopPropagation();
        toggle();
    };

    const handleHeaderClick = (e: React.MouseEvent) => {
        // Если клик был по logoBox, не навигируем
        if ((e.target as HTMLElement).closest(`.${styles.logoBox}`)) {
            return;
        }
        e.preventDefault();
        navigate('/welcome');
    };

    return (
        <div className={styles.headerContainer}>
            <div className={styles.headerButton} onClick={handleHeaderClick} title="На главную">
                <div 
                    className={styles.logoBox}
                    onMouseEnter={() => setIsHovered(true)}
                    onMouseLeave={() => setIsHovered(false)}
                    onClick={handleLogoClick}
                    title={isCollapsed ? 'Развернуть панель' : 'Свернуть панель'}
                >
                    {isHovered ? (
                        isCollapsed ? (
                            <PanelLeftOpen className={styles.logoIcon} />
                        ) : (
                            <PanelLeftClose className={styles.logoIcon} />
                        )
                    ) : (
                        <Bot className={styles.logoIcon} />
                    )}
                </div>
                <div className={styles.infoBox}>
                    <span className={styles.projectName}>Платформа QA-агентов</span>
                    <span className={styles.projectPlan}>v1.1.2</span>
                </div>
            </div>
        </div>
    );
};
