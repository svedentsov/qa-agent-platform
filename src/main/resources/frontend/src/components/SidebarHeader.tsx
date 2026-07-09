import React, { FC, useEffect, useState } from 'react';
import { Bot, PanelLeftClose, PanelLeftOpen } from 'lucide-react';
import { useRouter } from '../hooks/useRouter';
import { syncSidebarClass, useSidebarStore } from '../state/useSidebarStore';
import styles from './SidebarHeader.module.css';

export const SidebarHeader: FC = () => {
    const { navigate } = useRouter();
    const { isCollapsed, toggle } = useSidebarStore();
    const [isHovered, setIsHovered] = useState(false);

    useEffect(() => {
        syncSidebarClass(isCollapsed);
    }, [isCollapsed]);

    const handleLogoClick = (event: React.MouseEvent<HTMLButtonElement>) => {
        event.preventDefault();
        event.stopPropagation();
        toggle();
    };

    const handleHeaderClick = (event: React.MouseEvent) => {
        if ((event.target as HTMLElement).closest(`.${styles.logoBox}`)) {
            return;
        }
        event.preventDefault();
        navigate('/welcome');
    };

    return (
        <div className={styles.headerContainer}>
            <div className={styles.headerButton} onClick={handleHeaderClick} title="На главную">
                <button
                    type="button"
                    className={styles.logoBox}
                    onMouseEnter={() => setIsHovered(true)}
                    onMouseLeave={() => setIsHovered(false)}
                    onClick={handleLogoClick}
                    aria-label={isCollapsed ? 'Развернуть панель' : 'Свернуть панель'}
                    title={isCollapsed ? 'Развернуть панель' : 'Свернуть панель'}
                    data-button-height="auto"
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
                </button>
                <div className={styles.infoBox}>
                    <span className={styles.projectName}>QA Agent Platform</span>
                    <span className={styles.projectPlan}>v1.1.2</span>
                </div>
            </div>
        </div>
    );
};
