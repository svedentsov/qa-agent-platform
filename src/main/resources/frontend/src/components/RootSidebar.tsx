import React, { useRef } from 'react';
import { MessageSquare, Files, Shapes, BookText, Terminal, Brain } from 'lucide-react';
import { useRouter } from '../hooks/useRouter';
import { useSessionStore } from '../state/sessionStore';
import { useSlidingHighlight } from '../hooks/useSlidingHighlight';
import { ThemeToggle } from './ThemeToggle';
import { SidebarButton } from './SidebarButton';
import { UserMenu } from './UserMenu';
import { SidebarHeader } from './SidebarHeader'; // Импортируем новый компонент
import styles from './RootSidebar.module.css';

interface NavItemProps {
  href: string;
  label: string;
  icon: React.ReactNode;
  isActive: boolean;
}

const NavItem: React.FC<NavItemProps> = ({ href, label, icon, isActive }) => {
  const { navigate } = useRouter();
  const lastActiveSessionId = useSessionStore(state => state.lastActiveSessionId);

  const handleClick = (e: React.MouseEvent) => {
    e.preventDefault();

    if (href === '/chat' && lastActiveSessionId) {
        navigate(`/chat?sessionId=${lastActiveSessionId}`);
    } else {
        navigate(href);
    }
  };

  return (
      <li data-highlight-id={href}>
         <SidebarButton
            icon={icon}
            label={label}
            isActive={isActive}
            onClick={handleClick}
         />
      </li>
  );
};

export const RootSidebar: React.FC = () => {
    const { pathname } = useRouter();
    const navRef = useRef<HTMLUListElement>(null);

    const navItems = [
        { href: "/chat", label: "Чаты", icon: <MessageSquare size={20} /> },
        { href: "/files", label: "Файлы", icon: <Files size={20} /> },
        { href: "/agents", label: "Агенты", icon: <Shapes size={20} /> },
        { href: "/models", label: "Модели", icon: <Brain size={20} /> },
        { href: "/prompts", label: "Промпты", icon: <Terminal size={20} /> },
        { href: "/docs", label: "Документация", icon: <BookText size={20} /> },
    ];

    const activeNavId = navItems.find(item => pathname.startsWith(item.href) || (pathname === '/' && item.href === '/chat'))?.href ?? null;

    const highlightStyle = useSlidingHighlight(navRef, activeNavId, { direction: 'vertical' });

    return (
        <aside className={styles.rootSidebar}>
            {/* Вставляем новый заголовок в начало сайдбара */}
            <SidebarHeader />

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
                       />
                    ))}
                </ul>
            </nav>

            <div className={styles.sidebarFooter}>
                {/* Переключатель темы */}
                <ThemeToggle />

                {/* Блок пользователя в самом низу */}
                <UserMenu />
            </div>
        </aside>
    );
};
