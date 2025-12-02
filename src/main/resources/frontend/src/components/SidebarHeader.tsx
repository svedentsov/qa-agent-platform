import React, { FC } from 'react';
import { Bot } from 'lucide-react';
import { useRouter } from '../hooks/useRouter';
import styles from './SidebarHeader.module.css';

/**
 * Компонент заголовка боковой панели.
 * Отображает название продукта и ведет на главную страницу при клике.
 */
export const SidebarHeader: FC = () => {
    const { navigate } = useRouter();

    const handleClick = (e: React.MouseEvent) => {
        e.preventDefault();
        // Переход на главную страницу (обычно это чат)
        navigate('/chat');
    };

    return (
        <div className={styles.headerContainer}>
            <a href="/chat" className={styles.headerButton} onClick={handleClick} title="На главную">
                <div className={styles.logoBox}>
                    <Bot className={styles.logoIcon} />
                </div>
                <div className={styles.infoBox}>
                    <span className={styles.projectName}>QA RAG Платформа</span>
                    <span className={styles.projectPlan}>v1.0.0 Beta</span>
                </div>
            </a>
        </div>
    );
};
