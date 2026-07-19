import { useCallback, useLayoutEffect, useMemo, useRef, useState } from 'react';
import type {
  KeyboardEvent as ReactKeyboardEvent,
  MouseEvent as ReactMouseEvent,
  PointerEvent as ReactPointerEvent,
  ReactNode,
} from 'react';
import {
  Activity,
  AlertTriangle,
  BarChart3,
  BookOpen,
  Bot,
  Brain,
  Calendar,
  CalendarDays,
  ChevronDown,
  ClipboardCheck,
  Clock,
  Database,
  DatabaseZap,
  FlaskConical,
  GitBranch,
  GitCompare,
  GitMerge,
  History,
  Library,
  ListTodo,
  MessageSquare,
  Network,
  Plug,
  Shapes,
  ShieldAlert,
  ShieldCheck,
  SlidersHorizontal,
  Sparkles,
  ScrollText,
  Table2,
  Terminal,
  TrendingDown,
  Users,
} from 'lucide-react';
import { useRouter } from '../hooks/useRouter';
import { useSlidingHighlight } from '../hooks/useSlidingHighlight';
import { useTestCasesStore } from '../features/tms/useTestCasesStore';
import { useSidebarStore } from '../state/useSidebarStore';
import { SidebarButton } from './SidebarButton';
import { UserMenu } from './UserMenu';
import { SidebarHeader } from './SidebarHeader';
import { ScrollOverlay } from './scroll/organisms/ScrollOverlay';
import { useUserStore } from '../state/useUserStore';
import { useAuditNavigationCapability } from '../features/audit/hooks/useAuditNavigationCapability';
import { canUseAdminControlPlane, PERMISSIONS } from '../features/iam/permissions/permissionSelectors';
import styles from './RootSidebar.module.css';

interface NavLeaf {
  href: string;
  label: string;
  icon: ReactNode;
}

interface NavGroup {
  id: string;
  label: string;
  icon: ReactNode;
  children: NavLeaf[];
}

type NavEntry = NavLeaf | NavGroup;

const isGroup = (item: NavEntry): item is NavGroup => 'children' in item;

const isPrimaryMousePointer = (event: ReactPointerEvent<HTMLElement>) => (
  (!event.pointerType || event.pointerType === 'mouse') && (event.button === 0 || event.button === undefined)
);

interface NavItemProps extends NavLeaf {
  isActive: boolean;
  isKeyboardHidden?: boolean;
  isSubItem?: boolean;
}

const NavItem = ({ href, label, icon, isActive, isKeyboardHidden, isSubItem }: NavItemProps) => {
  const { navigate, pathname } = useRouter();
  const isTestCaseFormDirty = useTestCasesStore((state) => state.isTestCaseFormDirty);
  const suppressNextClickRef = useRef(false);

  const isOnTestCaseEditPage =
    pathname.startsWith('/tms/') && (pathname.includes('/edit') || pathname.includes('/create') || pathname.includes('/new'));

  const clearSuppressedClick = useCallback(() => {
    window.setTimeout(() => {
      suppressNextClickRef.current = false;
    }, 0);
  }, []);

  const navigateFromPress = useCallback((e: ReactMouseEvent<HTMLButtonElement> | ReactPointerEvent<HTMLButtonElement>) => {
    const button = e.button ?? 0;

    if (e.ctrlKey || e.metaKey || button === 1) {
      e.preventDefault();
      window.open(href, '_blank');
      return true;
    }

    if (button !== 0) {
      return false;
    }

    if (isOnTestCaseEditPage && isTestCaseFormDirty) {
      const confirmed = confirm('Есть несохраненные изменения в тест-кейсе. Покинуть страницу без сохранения?');
      if (!confirmed) {
        return true;
      }
    }

    navigate(href);
    return true;
  }, [href, isOnTestCaseEditPage, isTestCaseFormDirty, navigate]);

  const handlePointerDown = (e: ReactPointerEvent<HTMLButtonElement>) => {
    if (e.pointerType && e.pointerType !== 'mouse') {
      return;
    }

    if (e.button !== 0 && e.button !== 1 && e.button !== undefined) {
      return;
    }

    suppressNextClickRef.current = navigateFromPress(e);
  };

  const handlePointerUp = () => {
    clearSuppressedClick();
  };

  const handlePointerCancel = () => {
    suppressNextClickRef.current = false;
  };

  const handleClick = (e: ReactMouseEvent<HTMLButtonElement>) => {
    if (suppressNextClickRef.current) {
      e.preventDefault();
      suppressNextClickRef.current = false;
      return;
    }

    navigateFromPress(e);
  };

  const handleAuxClick = (e: ReactMouseEvent<HTMLButtonElement>) => {
    if (suppressNextClickRef.current) {
      e.preventDefault();
      suppressNextClickRef.current = false;
      return;
    }

    navigateFromPress(e);
  };

  return (
    <li data-highlight-id={href} className={styles.navItem}>
      <SidebarButton
        icon={icon}
        label={label}
        isActive={isActive}
        isSubItem={isSubItem}
        onPointerDown={handlePointerDown}
        onPointerUp={handlePointerUp}
        onPointerCancel={handlePointerCancel}
        onClick={handleClick}
        onAuxClick={handleAuxClick}
        data-sidebar-nav-item="true"
        data-sidebar-nav-hidden={isKeyboardHidden ? 'true' : undefined}
      />
    </li>
  );
};

interface NavGroupItemProps {
  group: NavGroup;
  isActive: boolean;
  isOpen: boolean;
  isCollapsed: boolean;
  activeNavId: string | null;
  onToggle: () => void;
}

const NavGroupItem = ({ group, isActive, isOpen, isCollapsed, activeNavId, onToggle }: NavGroupItemProps) => {
  const suppressNextClickRef = useRef(false);

  const clearSuppressedClick = useCallback(() => {
    window.setTimeout(() => {
      suppressNextClickRef.current = false;
    }, 0);
  }, []);

  const triggerToggleFromPress = (e: ReactPointerEvent<HTMLButtonElement>) => {
    if (!isPrimaryMousePointer(e)) {
      return;
    }

    suppressNextClickRef.current = true;
    onToggle();
  };

  const handlePointerUp = (e: ReactPointerEvent<HTMLButtonElement>) => {
    if (e.pointerType === 'mouse') {
      e.currentTarget.blur();
    }

    clearSuppressedClick();
  };

  const handlePointerCancel = () => {
    clearSuppressedClick();
  };

  const handleClick = (e: ReactMouseEvent<HTMLButtonElement>) => {
    if (suppressNextClickRef.current) {
      e.preventDefault();
      suppressNextClickRef.current = false;
      return;
    }

    onToggle();
  };

  return (
    <li className={styles.navGroup} data-highlight-id={group.id}>
      <button
        type="button"
        className={`${styles.groupButton} ${isActive ? styles.groupButtonActive : ''}`}
        onPointerDown={triggerToggleFromPress}
        onPointerUp={handlePointerUp}
        onPointerCancel={handlePointerCancel}
        onClick={handleClick}
        aria-expanded={isOpen}
        aria-controls={`${group.id}-items`}
        data-sidebar-nav-item="true"
        data-button-height="auto"
      >
        <span className={styles.groupIcon}>{group.icon}</span>
        <span className={styles.groupLabel}>{group.label}</span>
        <ChevronDown size={16} className={`${styles.groupChevron} ${isOpen ? styles.groupChevronOpen : ''}`} />
      </button>
      {isOpen && (
        <ul id={`${group.id}-items`} className={styles.subNavList}>
          {group.children.map((child) => (
            <NavItem key={child.href} {...child} isActive={activeNavId === child.href} isKeyboardHidden={isCollapsed} isSubItem />
          ))}
        </ul>
      )}
    </li>
  );
};

export const RootSidebar = () => {
  const { pathname } = useRouter();
  const user = useUserStore((state) => state.user);
  const canViewAudit = useAuditNavigationCapability(user);
  const canViewUsers = canUseAdminControlPlane(user, PERMISSIONS.IAM_USERS_VIEW);
  const canViewRoles = canUseAdminControlPlane(user, PERMISSIONS.IAM_ROLES_VIEW);
  const isCollapsed = useSidebarStore((state) => state.isCollapsed);
  const openGroupIds = useSidebarStore((state) => state.openGroupIds);
  const toggleSidebarGroup = useSidebarStore((state) => state.toggleGroup);
  const openSidebarGroups = useSidebarStore((state) => state.openGroups);
  const navScrollRef = useRef<HTMLDivElement>(null);
  const navRef = useRef<HTMLUListElement>(null);
  const [navScrollEdges, setNavScrollEdges] = useState({ top: false, bottom: false });
  const navItems: NavEntry[] = useMemo(() => [
    { href: '/chat', label: 'Чаты', icon: <MessageSquare size={20} /> },
    { href: '/knowledge', label: 'База знаний', icon: <BookOpen size={20} /> },
    { href: '/tms', label: 'Тестирование', icon: <ClipboardCheck size={20} /> },
    { href: '/issues', label: 'Задачи', icon: <ListTodo size={20} /> },
    { href: '/data-tools', label: 'Инструменты данных', icon: <Database size={20} /> },
    {
      id: 'schedule',
      label: 'Расписание',
      icon: <Clock size={20} />,
      children: [
        { href: '/schedule', label: 'Лента', icon: <CalendarDays size={18} /> },
        { href: '/schedule/failures', label: 'Сбои', icon: <AlertTriangle size={18} /> },
        { href: '/schedule/reliability', label: 'Надежность', icon: <Activity size={18} /> },
        { href: '/schedule/mappings', label: 'Сопоставления', icon: <Network size={18} /> },
        { href: '/schedule/list', label: 'Список', icon: <Calendar size={18} /> },
      ],
    },
    { href: '/models', label: 'Модели', icon: <Brain size={20} /> },
    {
      id: 'metrics',
      label: 'Метрики',
      icon: <BarChart3 size={20} />,
      children: [
        { href: '/agentops/agents/evaluation', label: 'Метрики агентов', icon: <Bot size={18} /> },
        { href: '/agentops/evaluation-models', label: 'Политики', icon: <ShieldCheck size={18} /> },
        { href: '/agentops/evaluation-profiles/new', label: 'Профили оценки', icon: <SlidersHorizontal size={18} /> },
        { href: '/agentops/formula-lab', label: 'Лаборатория формул', icon: <FlaskConical size={18} /> },
        { href: '/agentops/normalization', label: 'Нормализация', icon: <SlidersHorizontal size={18} /> },
        { href: '/agentops/domains-profiles', label: 'Домены и профили', icon: <Table2 size={18} /> },
        { href: '/agentops/profile-comparison', label: 'Сравнение профилей', icon: <GitCompare size={18} /> },
        { href: '/agentops/ab-experiments', label: 'A/B-эксперименты', icon: <GitCompare size={18} /> },
        { href: '/agentops/metric-domains', label: 'Домены метрик', icon: <Table2 size={18} /> },
        { href: '/agentops/domain-management', label: 'Управление доменами', icon: <Table2 size={18} /> },
        { href: '/agentops/metrics-hub', label: 'Центр метрик', icon: <BarChart3 size={18} /> },
        { href: '/agentops/trends-drift', label: 'Тренды и дрейф', icon: <TrendingDown size={18} /> },
        { href: '/agentops/metric-catalog', label: 'Каталог метрик', icon: <BarChart3 size={18} /> },
        { href: '/agentops/signal-coverage-matrix', label: 'Матрица покрытия', icon: <Table2 size={18} /> },
        { href: '/agentops/signal-domain-usage-matrix', label: 'Сигналы по доменам', icon: <Table2 size={18} /> },
        { href: '/agentops/raw-signals', label: 'Каталог сигналов', icon: <DatabaseZap size={18} /> },
        { href: '/agentops/signal-contracts', label: 'Схемы и контракты', icon: <DatabaseZap size={18} /> },
        { href: '/agentops/signal-anomalies', label: 'Аномалии сигналов', icon: <ShieldAlert size={18} /> },
        { href: '/agentops/metric-library', label: 'Библиотека метрик', icon: <Library size={18} /> },
        { href: '/agentops/metric-relations', label: 'Связи метрик', icon: <GitBranch size={18} /> },
        { href: '/agentops/signal-metric-mappings', label: 'Маппинг сигналов', icon: <GitBranch size={18} /> },
        { href: '/agentops/signal-quality-rules', label: 'Правила качества сигналов', icon: <ShieldAlert size={18} /> },
        { href: '/agentops/evaluation-alerts', label: 'Оповещения об оценках', icon: <AlertTriangle size={18} /> },
        { href: '/agentops/alerts-escalations', label: 'Алерты и эскалации', icon: <ShieldAlert size={18} /> },
        { href: '/agentops/source-health', label: 'Здоровье источников', icon: <DatabaseZap size={18} /> },
        { href: '/agentops/security-compliance', label: 'Безопасность и соответствие', icon: <ShieldCheck size={18} /> },
      ],
    },
    { href: '/integrations', label: 'Интеграции', icon: <Plug size={20} /> },
    {
      id: 'agents',
      label: 'Агенты',
      icon: <Shapes size={20} />,
      children: [
        { href: '/agents', label: 'Агенты', icon: <Shapes size={18} /> },
        { href: '/skills', label: 'Скилы', icon: <Sparkles size={18} /> },
        { href: '/agent-skill-curator', label: 'Куратор скилов', icon: <GitMerge size={18} /> },
        { href: '/agent-doctor-health', label: 'Здоровье агентов', icon: <Activity size={18} /> },
        { href: '/agent-experience-memory', label: 'Память опыта', icon: <DatabaseZap size={18} /> },
        { href: '/agent-learning', label: 'Контур обучения', icon: <GitCompare size={18} /> },
        { href: '/agent-learning/journey', label: 'Путь обучения', icon: <History size={18} /> },
      ],
    },
    {
      id: 'ai-agent-testing',
      label: 'Тестирование агентов',
      icon: <FlaskConical size={20} />,
      children: [
        { href: '/ai-agent-testing', label: 'Обзор', icon: <Sparkles size={18} /> },
        { href: '/ai-agent-testing/scenarios', label: 'Сценарии', icon: <ClipboardCheck size={18} /> },
        { href: '/ai-agent-testing/scenarios/new', label: 'Новый сценарий', icon: <Sparkles size={18} /> },
        { href: '/ai-agent-testing/trajectories', label: 'Записи выполнения', icon: <Activity size={18} /> },
        { href: '/ai-agent-testing/post-run-reviews', label: 'Ревью после запуска', icon: <GitCompare size={18} /> },
        { href: '/ai-agent-testing/task-board', label: 'Доска задач', icon: <ListTodo size={18} /> },
        { href: '/agent-runtime/task-workspaces', label: 'Окружения задач', icon: <GitBranch size={18} /> },
        { href: '/ai-agent-testing/scenario-library', label: 'Библиотека и покрытие', icon: <Library size={18} /> },
        { href: '/agentops/support-quality', label: 'Доменные оценки', icon: <ShieldCheck size={18} /> },
      ],
    },
    { href: '/pipelines', label: 'Пайплайны', icon: <GitBranch size={20} /> },
    { href: '/agent-history', label: 'История запусков', icon: <History size={20} /> },
    { href: '/prompts', label: 'Промпты', icon: <Terminal size={20} /> },
    ...(canViewUsers ? [{ href: '/users', label: 'Пользователи', icon: <Users size={20} /> }] : []),
    ...(canViewRoles ? [{ href: '/access', label: 'Права и роли', icon: <ShieldCheck size={20} /> }] : []),
    ...(canViewAudit ? [{ href: '/audit', label: 'Аудит', icon: <ScrollText size={20} /> }] : []),
  ], [canViewAudit, canViewRoles, canViewUsers]);

  const leafItems = useMemo(
    () => navItems.flatMap((item) => (isGroup(item) ? item.children : [item])),
    [navItems]
  );

  const isActivePath = useCallback((href: string) => (
    pathname === href
    || pathname.startsWith(`${href}/`)
    || (href.endsWith('/') && pathname.startsWith(href))
    || (href === '/ai-agent-testing/scenario-library' && pathname.startsWith('/ai-agent-testing/scenario-coverage-matrix'))
    || (href === '/agentops/failure-diagnostics' && pathname.startsWith('/agentops/runs/') && pathname.endsWith('/failure-diagnostics'))
    || (pathname === '/' && href === '/chat')
  ), [pathname]);

  const activeNavId =
    [...leafItems].sort((left, right) => right.href.length - left.href.length).find((item) => isActivePath(item.href))?.href ?? null;

  const activeGroupIds = useMemo(
    () => {
      const ids = navItems
        .filter(isGroup)
        .filter((group) => group.children.some((child) => child.href === activeNavId))
        .map((group) => group.id);
      const aiTestingContextRoute = (
        pathname.startsWith('/agentops/run-inspector')
        || pathname.startsWith('/agentops/evidence-trace')
        || pathname.startsWith('/agentops/run-lineage')
        || (pathname.startsWith('/agentops/runs/') && (
          pathname.endsWith('/failure-diagnostics')
          || pathname.endsWith('/monitoring')
        ))
      );
      if (aiTestingContextRoute && !ids.includes('ai-agent-testing')) {
        ids.push('ai-agent-testing');
      }
      if (!activeNavId && pathname.startsWith('/agentops/') && !ids.includes('metrics')) {
        ids.push('metrics');
      }
      return ids;
    },
    [activeNavId, navItems, pathname]
  );

  const openGroups = useMemo(
    () => (isCollapsed ? new Set<string>() : new Set(openGroupIds)),
    [isCollapsed, openGroupIds]
  );

  useLayoutEffect(() => {
    if (isCollapsed || activeGroupIds.length === 0) {
      return;
    }
    openSidebarGroups(activeGroupIds);
  }, [activeGroupIds, isCollapsed, openSidebarGroups]);

  const openGroupKey = Array.from(openGroups).sort().join('|');
  const activeGroupId = activeGroupIds[0] ?? null;
  const shouldHighlightGroup = isCollapsed || (activeGroupId !== null && activeNavId === null && !openGroups.has(activeGroupId));
  const activeHighlightId = shouldHighlightGroup
    ? (activeGroupIds[0] ?? activeNavId ?? null)
    : (activeNavId ?? activeGroupIds[0] ?? null);
  const highlightStyle = useSlidingHighlight(
    navRef,
    activeHighlightId,
    { direction: 'vertical', cacheKey: 'root-sidebar', animate: false },
    [openGroupKey, isCollapsed]
  );

  const updateNavScrollEdges = useCallback(() => {
    const scrollElement = navScrollRef.current;

    if (!scrollElement) {
      setNavScrollEdges((current) => (
        current.top || current.bottom ? { top: false, bottom: false } : current
      ));
      return;
    }

    const maxScrollTop = scrollElement.scrollHeight - scrollElement.clientHeight;
    const hasOverflow = maxScrollTop > 1;
    const nextEdges = {
      top: hasOverflow && scrollElement.scrollTop > 1,
      bottom: hasOverflow && scrollElement.scrollTop < maxScrollTop - 1,
    };

    setNavScrollEdges((current) => (
      current.top === nextEdges.top && current.bottom === nextEdges.bottom
        ? current
        : nextEdges
    ));
  }, []);

  useLayoutEffect(() => {
    updateNavScrollEdges();

    const scrollElement = navScrollRef.current;
    if (!scrollElement || typeof ResizeObserver === 'undefined') {
      return undefined;
    }

    const resizeObserver = new ResizeObserver(updateNavScrollEdges);
    resizeObserver.observe(scrollElement);
    if (navRef.current) {
      resizeObserver.observe(navRef.current);
    }

    return () => resizeObserver.disconnect();
  }, [activeHighlightId, isCollapsed, openGroupKey, updateNavScrollEdges]);

  const toggleGroup = (groupId: string) => {
    toggleSidebarGroup(groupId);
  };

  const getKeyboardNavButtons = useCallback(() => {
    const nav = navRef.current;
    if (!nav) {
      return [];
    }

    return Array.from(nav.querySelectorAll<HTMLButtonElement>('[data-sidebar-nav-item="true"]:not(:disabled)'))
      .filter((button) => button.dataset.sidebarNavHidden !== 'true');
  }, []);

  const handleNavKeyDown = useCallback((event: ReactKeyboardEvent<HTMLUListElement>) => {
    if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') {
      return;
    }

    const nav = navRef.current;
    const target = event.target as Node | null;
    if (!nav || !target || !nav.contains(target)) {
      return;
    }

    const buttons = getKeyboardNavButtons();
    if (buttons.length === 0) {
      return;
    }

    const activeElement = document.activeElement;
    const currentIndex = buttons.findIndex((button) => button === activeElement || button.contains(activeElement));
    const direction = event.key === 'ArrowDown' ? 1 : -1;
    const nextIndex = currentIndex === -1
      ? (direction === 1 ? 0 : buttons.length - 1)
      : (currentIndex + direction + buttons.length) % buttons.length;
    const nextButton = buttons[nextIndex];

    event.preventDefault();
    nextButton.focus({ preventScroll: true });
    nextButton.scrollIntoView({ block: 'nearest' });
  }, [getKeyboardNavButtons]);

  return (
    <aside className={styles.rootSidebar}>
      <SidebarHeader />
      <nav
        className={`${styles.nav} ${navScrollEdges.top ? styles.navScrolledTop : ''} ${navScrollEdges.bottom ? styles.navScrolledBottom : ''}`}
      >
        <ScrollOverlay
          ref={navScrollRef}
          className={styles.navScroll}
          hideHorizontalScrollbar
          hideScrollbarsWhenIdle
          onScroll={updateNavScrollEdges}
          verticalOverlayOffsetX={0}
          verticalOverlayScope="parent"
        >
          <ul ref={navRef} className={styles.navList} onKeyDown={handleNavKeyDown}>
            <li className={styles.highlight} style={highlightStyle} aria-hidden="true" />
            {navItems.map((item) => (
              isGroup(item) ? (
                <NavGroupItem
                  key={item.id}
                  group={item}
                  isActive={activeGroupIds.includes(item.id)}
                  isOpen={openGroups.has(item.id)}
                  isCollapsed={isCollapsed}
                  activeNavId={activeNavId}
                  onToggle={() => toggleGroup(item.id)}
                />
              ) : (
                <NavItem key={item.href} {...item} isActive={activeNavId === item.href} />
              )
            ))}
          </ul>
        </ScrollOverlay>
      </nav>
      <div className={styles.sidebarFooter}>
        <UserMenu />
      </div>
    </aside>
  );
};
