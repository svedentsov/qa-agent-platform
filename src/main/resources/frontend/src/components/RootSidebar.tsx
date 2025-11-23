import React, { useRef } from 'react';
import { MessageSquare, Files, Shapes, BookText, Terminal } from 'lucide-react';
import { useRouter } from '../hooks/useRouter';
import { useThemeStore } from '../state/useThemeStore';
import { useSessionStore } from '../state/sessionStore';
import { useSlidingHighlight } from '../hooks/useSlidingHighlight';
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
  const lastActiveSessionId = useSessionStore(state => state.lastActiveSessionId);

  const handleClick = (e: React.MouseEvent) => {
    e.preventDefault();

    // Логика "умной" навигации для чата
    if (href === '/chat' && lastActiveSessionId) {
        // Если пользователь кликает на "Чаты" и у него был открыт чат -> возвращаем его туда
        navigate(`/chat?sessionId=${lastActiveSessionId}`);
    } else {
        // Стандартная навигация
        navigate(href);
    }
  };

  const button = (
    <SidebarButton
      icon={icon}
      label={label}
      isActive={isActive}
      isCollapsed={isCollapsed}
      onClick={handleClick}
    />
  );

  return (
      <li data-highlight-id={href}>
          {isCollapsed ? <Tooltip content={label} position="right">{button}</Tooltip> : button}
      </li>
  );
};


/**
 * Корневая боковая панель (sidebar) для глобальной навигации по приложению.
 * @returns {React.ReactElement}
 */
export const RootSidebar: React.FC = () => {
    const { pathname } = useRouter();
    const isCollapsed = useThemeStore(state => state.sidebarMode === 'icon');
    const navRef = useRef<HTMLUListElement>(null);

    const navItems = [
        { href: "/chat", label: "Чаты", icon: <MessageSquare size={20} /> },
        { href: "/files", label: "Файлы", icon: <Files size={20} /> },
        { href: "/agents", label: "Агенты", icon: <Shapes size={20} /> },
        { href: "/prompts", label: "Промпты", icon: <Terminal size={20} /> },
        { href: "/docs", label: "API Docs", icon: <BookText size={20} /> },
    ];

    // Определяем ID активного элемента навигации
    const activeNavId = navItems.find(item => pathname.startsWith(item.href) || (pathname === '/' && item.href === '/chat'))?.href ?? null;

    const highlightStyle = useSlidingHighlight(navRef, activeNavId, { direction: 'vertical' });

    return (
        <aside className={styles.rootSidebar}>
            <nav className={styles.nav}>
                <div className={styles.highlight} style={highlightStyle} />
                <ul ref={navRef} className={styles.navList}>
                    {navItems.map(item => (
                       <NavItem
                           key={item.href}
                           href={item.href}
                           label={item.label}
                           icon={item.icon}
                           isActive={activeNavId === item.href}
                           isCollapsed={isCollapsed}
                       />
                    ))}
                </ul>
            </nav>
            <div className={styles.sidebarFooter}>
                <ThemeToggle isCollapsed={isCollapsed} />
            </div>
        </aside>
    );
};
