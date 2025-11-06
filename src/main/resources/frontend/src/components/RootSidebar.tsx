import React from 'react';
import { MessageSquare, Files, Shapes, BookText } from 'lucide-react';
import { useRouter } from '../hooks/useRouter';
import { useThemeStore } from '../state/useThemeStore';
import { Tooltip } from './Tooltip';
import { ThemeToggle } from './ThemeToggle';
import { SidebarButton } from './SidebarButton';
import styles from './RootSidebar.module.css';

/**
 * @interface NavItemProps
 * @description Пропсы для одного элемента навигации.
 */
interface NavItemProps {
  href: string;
  label: string;
  icon: React.ReactNode;
  isActive: boolean;
  isCollapsed: boolean;
}

const NavItem: React.FC<NavItemProps> = ({ href, label, icon, isActive, isCollapsed }) => {
  const { navigate } = useRouter();

  const button = (
    <SidebarButton
      icon={icon}
      label={label}
      isActive={isActive}
      isCollapsed={isCollapsed}
      onClick={(e) => {
        e.preventDefault();
        navigate(href);
      }}
    />
  );

  if (isCollapsed) {
      return <Tooltip content={label} position="right">{button}</Tooltip>;
  }

  return button;
};


/**
 * Корневая боковая панель (sidebar) для глобальной навигации по приложению.
 * <p>
 * Отображает основные разделы: "Чаты", "Файлы", "Агенты", "API Docs", а также
 * предоставляет доступ к глобальным действиям, таким как смена темы.
 * Адаптируется к свернутому (icon-only) режиму.
 */
export const RootSidebar: React.FC = () => {
    const { pathname } = useRouter();
    const isCollapsed = useThemeStore(state => state.sidebarMode === 'icon');

    return (
        <aside className={styles.rootSidebar}>
            <nav className={styles.nav}>
                <NavItem
                    href="/chat"
                    label="Чаты"
                    icon={<MessageSquare size={20} />}
                    isActive={pathname.startsWith('/chat') || pathname === '/'}
                    isCollapsed={isCollapsed}
                />
                <NavItem
                    href="/files"
                    label="Файлы"
                    icon={<Files size={20} />}
                    isActive={pathname.startsWith('/files')}
                    isCollapsed={isCollapsed}
                />
                <NavItem
                    href="/agents"
                    label="Агенты"
                    icon={<Shapes size={20} />}
                    isActive={pathname.startsWith('/agents')}
                    isCollapsed={isCollapsed}
                />
                <NavItem
                    href="/docs"
                    label="API Docs"
                    icon={<BookText size={20} />}
                    isActive={pathname.startsWith('/docs')}
                    isCollapsed={isCollapsed}
                />
            </nav>
            <div className={styles.sidebarFooter}>
                <ThemeToggle isCollapsed={isCollapsed} />
            </div>
        </aside>
    );
};
