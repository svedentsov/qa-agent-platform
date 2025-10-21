import React, { FC } from 'react';
import { useRouter } from '../hooks/useRouter';
import { AgentsHeaderToolbar } from '../features/agents/components/AgentsHeaderToolbar';
import { FileManagerHeaderToolbar } from '../features/file-manager/components/FileManagerHeaderToolbar';
import { ChatToolbar } from '../features/chat/components/ChatToolbar';
import { ThemeToggle } from './ThemeToggle'; // <-- Импортируем новый компонент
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
 * Определяет, какой контент должен быть в заголовке на основе текущего пути.
 * @param {string} pathname - Текущий путь из роутера.
 * @returns {HeaderContent} Объект с заголовком и/или компонентом тулбара.
 */
const getHeaderContent = (pathname: string): HeaderContent => {
    if (pathname.startsWith('/files')) {
        return { title: null, Toolbar: FileManagerHeaderToolbar };
    }
    if (pathname.startsWith('/agents')) {
        return { title: null, Toolbar: AgentsHeaderToolbar };
    }
    if (pathname.startsWith('/chat') || pathname === '/') {
        return { title: null, Toolbar: ChatToolbar };
    }
    return { title: 'Платформа AI Агентов', Toolbar: null };
};


/**
 * Глобальный компонент заголовка приложения.
 * Адаптивно отображает либо заголовок, либо соответствующую панель инструментов
 * в зависимости от текущего раздела.
 * @returns {React.ReactElement}
 */
export const Header: FC = () => {
    const { pathname } = useRouter();
    const { title, Toolbar } = getHeaderContent(pathname);

    return (
        <header className={styles.header}>
            <div className={styles.headerContent}>
                {Toolbar ? <Toolbar /> : <h1 className={styles.title}>{title}</h1>}
            </div>
            <div className={styles.rightActions}>
                <ThemeToggle />
                <UserNav />
            </div>
        </header>
    );
};
