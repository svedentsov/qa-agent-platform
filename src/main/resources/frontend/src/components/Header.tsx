import React, { FC } from 'react';
import { useRouter } from '../hooks/useRouter';
import { AgentsPageToolbar } from '../features/agents/components/AgentsPageToolbar';
import { FileManagerHeaderToolbar } from '../features/file-manager/components/FileManagerHeaderToolbar';
import { L6MonitorPageToolbar } from '../features/monitor/components/L6MonitorPageToolbar';
import { ChatToolbar } from '../features/chat/components/ChatToolbar';
import { useFilteredAgents } from '../features/agents/useAgentsPageStore';
import styles from './Header.module.css';

/**
 * @interface HeaderContent
 * @description Определяет, какой заголовок и тулбар отображать.
 */
interface HeaderContent {
  title: string | null;
  Toolbar: FC | null;
}

/**
 * Глобальный компонент заголовка приложения.
 * Отображает заголовок и панель инструментов, специфичную для текущей страницы.
 * @returns {React.ReactElement}
 */
export const Header: FC = () => {
    const { pathname } = useRouter();
    const { filteredCount, totalCount, isLevelFilterActive } = useFilteredAgents();

    const getHeaderContent = (pathname: string): HeaderContent => {
        if (pathname.startsWith('/files')) {
            return { title: 'Файловый менеджер', Toolbar: FileManagerHeaderToolbar };
        }
        if (pathname.startsWith('/agents')) {
            const countSuffix = isLevelFilterActive ? ` (${filteredCount}/${totalCount})` : '';
            return { title: `Каталог агентов${countSuffix}`, Toolbar: AgentsPageToolbar };
        }
        if (pathname.startsWith('/chat') || pathname === '/') {
            return { title: 'AI Чат', Toolbar: ChatToolbar };
        }
        if (pathname.startsWith('/monitor')) {
            return { title: 'L6: Монитор Ядра Сознания', Toolbar: L6MonitorPageToolbar };
        }
        return { title: 'Платформа AI Агентов', Toolbar: null };
    };

    const { title, Toolbar } = getHeaderContent(pathname);

    return (
        <header className={styles.header}>
            <div className={styles.headerContent}>
                {title && <h1 className={styles.title}>{title}</h1>}
            </div>
            <div className={styles.rightActions}>
                {Toolbar && <Toolbar />}
            </div>
        </header>
    );
};
