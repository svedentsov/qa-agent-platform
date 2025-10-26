import React from 'react';
import { MessageSquare, Files, Shapes, BrainCircuit } from 'lucide-react';
import { useRouter } from '../hooks/useRouter';
import { useThemeStore } from '../state/useThemeStore';
import { Tooltip } from './Tooltip';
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
 * Теперь включает Tooltip, который активируется в свернутом режиме.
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
  
  // Показываем Tooltip только в свернутом режиме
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
 * Корневая боковая панель для навигации между основными разделами приложения.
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
        </aside>
    );
};
