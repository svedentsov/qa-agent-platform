import React from 'react';
import { MessageSquare, Files, Shapes, BrainCircuit, Settings } from 'lucide-react';
import { useRouter } from '../hooks/useRouter';
import { useThemeStore } from '../state/useThemeStore';
import { Tooltip } from './Tooltip';
import { ThemeToggle } from './ThemeToggle';
import styles from './RootSidebar.module.css';

/**
 * @interface NavItemProps
 * @description Пропсы для одного элемента навигации.
 */
interface NavItemProps {
  /** @param {string} href - Целевой URL для навигации. */
  href: string;
  /** @param {string} label - Текстовая метка. */
  label: string;
  /** @param {React.ReactNode} icon - Иконка элемента. */
  icon: React.ReactNode;
  /** @param {boolean} isActive - Флаг, является ли этот элемент активным. */
  isActive: boolean;
  /** @param {boolean} isCollapsed - Флаг, свернута ли боковая панель. */
  isCollapsed: boolean;
}

/**
 * Презентационный компонент для одного элемента в боковой панели.
 * Включает Tooltip, который активируется в свернутом режиме.
 * @param {NavItemProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
const NavItem: React.FC<NavItemProps> = ({ href, label, icon, isActive, isCollapsed }) => {
  const { navigate } = useRouter();

  const linkContent = (
    <a
      href={href}
      className={`${styles.navItem} ${isActive ? styles.active : ''}`}
      onClick={(e) => {
        e.preventDefault();
        navigate(href);
      }}
      aria-label={label}
      aria-current={isActive ? 'page' : undefined}
    >
      <span className={styles.navIcon}>{icon}</span>
      <span className={styles.navLabel}>{label}</span>
    </a>
  );
  
  if (isCollapsed) {
      return (
          <Tooltip content={label} position="right">
              {linkContent}
          </Tooltip>
      );
  }

  return linkContent;
};

/**
 * Компонент-заглушка для аватара и меню пользователя.
 */
const UserNav: React.FC<{ isCollapsed: boolean }> = ({ isCollapsed }) => {
    const userNavContent = (
        <div className={styles.userNav}>
            <div className={styles.avatar}>
                <span>PA</span>
            </div>
        </div>
    );
    if (isCollapsed) {
        return <Tooltip content="Профиль пользователя" position="right">{userNavContent}</Tooltip>;
    }
    return userNavContent;
};


/**
 * Корневая боковая панель для навигации и глобальных действий.
 * @returns {React.ReactElement}
 */
export const RootSidebar: React.FC = () => {
    const { pathname } = useRouter();
    const isCollapsed = useThemeStore(state => state.sidebarMode === 'icon');

    return (
        <aside className={styles.rootSidebar}>
            <nav className={styles.nav}>
                <NavItem
                    href="/chat"
                    label="AI Чат"
                    icon={<MessageSquare size={20} />}
                    isActive={pathname.startsWith('/chat') || pathname === '/'}
                    isCollapsed={isCollapsed}
                />
                <NavItem
                    href="/files"
                    label="Файловый менеджер"
                    icon={<Files size={20} />}
                    isActive={pathname.startsWith('/files')}
                    isCollapsed={isCollapsed}
                />
                <NavItem
                    href="/agents"
                    label="Каталог агентов"
                    icon={<Shapes size={20} />}
                    isActive={pathname.startsWith('/agents')}
                    isCollapsed={isCollapsed}
                />
                <NavItem
                    href="/monitor"
                    label="L6 Монитор"
                    icon={<BrainCircuit size={20} />}
                    isActive={pathname.startsWith('/monitor')}
                    isCollapsed={isCollapsed}
                />
            </nav>
            <div className={styles.sidebarFooter}>
                <ThemeToggle isCollapsed={isCollapsed} />
                <UserNav isCollapsed={isCollapsed} />
            </div>
        </aside>
    );
};
