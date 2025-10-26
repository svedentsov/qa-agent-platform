import React, { FC } from 'react';
import { useRouter } from '../hooks/useRouter';
import { AgentsPageToolbar } from '../features/agents/components/AgentsPageToolbar';
import { FileManagerHeaderToolbar } from '../features/file-manager/components/FileManagerHeaderToolbar';
import { L6MonitorPageToolbar } from '../features/monitor/components/L6MonitorPageToolbar';
import { ChatToolbar } from '../features/chat/components/ChatToolbar';
import { ThemeToggle } from './ThemeToggle';
import { useFilteredAgents } from '../features/agents/useAgentsPageStore'; // Импортируем новый хук-селектор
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
 * Компонент-заглушка для аватара и меню пользователя.
 * @returns {React.ReactElement}
 */
const UserNav: FC = () => (
  <div className={styles.userNav}>
    <div className={styles.avatar}>
      <span>PA</span>
    </div>
  </div>
);

/**
 * Глобальный компонент заголовка приложения.
 * @returns {React.ReactElement}
 */
export const Header: FC = () => {
    const { pathname } = useRouter();
    // Подписываемся на уже отфильтрованные данные из стора
    const { filteredCount, totalCount } = useFilteredAgents();

    const getHeaderContent = (pathname: string): HeaderContent => {
        if (pathname.startsWith('/files')) {
            return { title: 'Файловый менеджер', Toolbar: FileManagerHeaderToolbar };
        }
        if (pathname.startsWith('/agents')) {
            // Формируем заголовок на основе данных из селектора
            const isFiltered = filteredCount !== totalCount;
            const count = isFiltered ? `(${filteredCount}/${totalCount})` : `(${totalCount})`;
            return { title: `Каталог агентов ${totalCount > 0 ? count : ''}`, Toolbar: AgentsPageToolbar };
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
                <ThemeToggle />
                <UserNav />
            </div>
        </header>
    );
};
