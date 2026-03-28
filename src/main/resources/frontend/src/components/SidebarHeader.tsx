import React, { FC } from 'react';
import { Bot } from 'lucide-react';
import { useRouter } from '../hooks/useRouter';
import styles from './SidebarHeader.module.css';

export const SidebarHeader: FC = () => {
    const { navigate } = useRouter();

    const handleClick = (e: React.MouseEvent) => {
        e.preventDefault();
        navigate('/chat');
    };

    return (
        <div className={styles.headerContainer}>
            <a href="/chat" className={styles.headerButton} onClick={handleClick} title="На главную">
                <div className={styles.logoBox}>
                    <Bot className={styles.logoIcon} />
                </div>
                <div className={styles.infoBox}>
                    <span className={styles.projectName}>AI Agent Platform</span>
                    <span className={styles.projectPlan}>v1.1.2</span>
                </div>
            </a>
        </div>
    );
};
