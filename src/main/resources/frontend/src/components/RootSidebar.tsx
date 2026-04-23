import React, { useRef } from 'react';
import {
  Activity,
  BookOpen,
  Brain,
  ClipboardCheck,
  Clock,
  Database,
  GitBranch,
  History,
  ListTodo,
  MessageSquare,
  Plug,
  Settings,
  Shapes,
  Terminal,
} from 'lucide-react';
import { useRouter } from '../hooks/useRouter';
import { useSlidingHighlight } from '../hooks/useSlidingHighlight';
import { useTestCasesStore } from '../features/tms/useTestCasesStore';
import { SidebarButton } from './SidebarButton';
import { UserMenu } from './UserMenu';
import { SidebarHeader } from './SidebarHeader';
import { SystemMetricsWidget } from './SystemMetricsWidget';
import { ScrollOverlay } from './scroll/organisms/ScrollOverlay';
import styles from './RootSidebar.module.css';

interface NavItemProps {
  href: string;
  label: string;
  icon: React.ReactNode;
  isActive: boolean;
}

const NavItem: React.FC<NavItemProps> = ({ href, label, icon, isActive }) => {
  const { navigate, pathname } = useRouter();
  const isTestCaseFormDirty = useTestCasesStore((state) => state.isTestCaseFormDirty);

  const isOnTestCaseEditPage =
    pathname.startsWith('/tms/') && (pathname.includes('/edit') || pathname.includes('/create') || pathname.includes('/new'));

  const getTargetUrl = (): string => href;

  const handleClick = (e: React.MouseEvent) => {
    if (e.ctrlKey || e.metaKey || e.button === 1) {
      e.preventDefault();
      window.open(getTargetUrl(), '_blank');
      return;
    }
    e.preventDefault();

    if (isOnTestCaseEditPage && isTestCaseFormDirty) {
      const confirmed = confirm('Есть несохраненные изменения в тест-кейсе. Покинуть страницу без сохранения?');
      if (!confirmed) {
        return;
      }
    }

    navigate(getTargetUrl());
  };

  const handleAuxClick = (e: React.MouseEvent) => {
    if (e.button === 1) {
      e.preventDefault();
      window.open(getTargetUrl(), '_blank');
    }
  };

  return (
    <li data-highlight-id={href} className={styles.navItem}>
      <SidebarButton icon={icon} label={label} isActive={isActive} onClick={handleClick} onAuxClick={handleAuxClick} />
    </li>
  );
};

export const RootSidebar: React.FC = () => {
  const { pathname } = useRouter();
  const navRef = useRef<HTMLUListElement>(null);
  const navItems = [
    { href: '/chat', label: 'Чаты', icon: <MessageSquare size={20} /> },
    { href: '/knowledge', label: 'База знаний', icon: <BookOpen size={20} /> },
    { href: '/tms', label: 'Тестирование', icon: <ClipboardCheck size={20} /> },
    { href: '/issues', label: 'Задачи', icon: <ListTodo size={20} /> },
    { href: '/data-tools', label: 'Инструменты данных', icon: <Database size={20} /> },
    { href: '/schedule', label: 'Расписание', icon: <Clock size={20} /> },
    { href: '/models', label: 'Модели', icon: <Brain size={20} /> },
    { href: '/agentops/observability', label: 'Наблюдаемость', icon: <Activity size={20} /> },
    { href: '/integrations', label: 'Интеграции', icon: <Plug size={20} /> },
    { href: '/agents', label: 'Агенты', icon: <Shapes size={20} /> },
    { href: '/pipelines', label: 'Пайплайны', icon: <GitBranch size={20} /> },
    { href: '/agent-history', label: 'История запусков', icon: <History size={20} /> },
    { href: '/prompts', label: 'Промпты', icon: <Terminal size={20} /> },
    { href: '/settings', label: 'Настройки', icon: <Settings size={20} /> },
  ];

  const activeNavId =
    navItems.find((item) => pathname.startsWith(item.href) || (pathname === '/' && item.href === '/chat'))?.href ?? null;

  const highlightStyle = useSlidingHighlight(navRef, activeNavId, { direction: 'vertical' });

  return (
    <aside className={styles.rootSidebar}>
      <SidebarHeader />
      <nav className={styles.nav}>
        <ScrollOverlay className={styles.navScroll}>
          <ul ref={navRef} className={styles.navList}>
            <div className={styles.highlight} style={highlightStyle} />
            {navItems.map((item) => (
              <NavItem key={item.href} href={item.href} label={item.label} icon={item.icon} isActive={activeNavId === item.href} />
            ))}
          </ul>
        </ScrollOverlay>
      </nav>
      <div className={styles.sidebarFooter}>
        <SystemMetricsWidget />
        <UserMenu />
      </div>
    </aside>
  );
};

