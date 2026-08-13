import { useCallback, useLayoutEffect, useMemo, useRef, useState } from 'react';
import type {
  KeyboardEvent as ReactKeyboardEvent,
  MouseEvent as ReactMouseEvent,
  PointerEvent as ReactPointerEvent,
  ReactNode,
} from 'react';
import { createPortal } from 'react-dom';
import {
  Activity,
  AlertTriangle,
  BarChart3,
  BookOpen,
  Bot,
  Brain,
  ChevronDown,
  ClipboardCheck,
  Clock,
  Database,
  DatabaseZap,
  FlaskConical,
  FolderKanban,
  GitBranch,
  GitCompare,
  GitMerge,
  History,
  Library,
  ListTodo,
  MessageSquare,
  Palette,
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
import {
  clampRootSidebarWidth,
  getCompactRootSidebarMaximumWidth,
  getRootSidebarDragWidth,
  getRootSidebarMaximumWidth,
  ROOT_SIDEBAR_COLLAPSE_THRESHOLD,
  ROOT_SIDEBAR_DEFAULT_WIDTH,
  ROOT_SIDEBAR_KEYBOARD_STEP,
  ROOT_SIDEBAR_MIN_WIDTH,
  syncSidebarWidth,
  useSidebarStore,
} from '../state/useSidebarStore';
import { SidebarButton } from './SidebarButton';
import { UserMenu } from './UserMenu';
import { SidebarHeader } from './SidebarHeader';
import { ScrollOverlay } from './scroll/organisms/ScrollOverlay';
import { useUserStore } from '../state/useUserStore';
import { useAuditNavigationCapability } from '../features/audit/hooks/useAuditNavigationCapability';
import { canUseAdminControlPlane, PERMISSIONS } from '../features/iam/permissions/permissionSelectors';
import { confirmAction } from './confirmation/confirmAction';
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

const RESIZE_INTERACTION_EVENTS = [
  'pointerdown',
  'pointermove',
  'pointerup',
  'pointercancel',
  'mousedown',
  'mousemove',
  'mouseup',
  'click',
  'dblclick',
  'contextmenu',
  'wheel',
  'touchstart',
  'touchmove',
] as const;

interface ResizeInteractionShieldProps {
  onResizePointerMove: (event: PointerEvent) => void;
  onResizePointerUp: (event: PointerEvent) => void;
  onResizePointerCancel: (event: PointerEvent) => void;
}

const ResizeInteractionShield = ({
  onResizePointerMove,
  onResizePointerUp,
  onResizePointerCancel,
}: ResizeInteractionShieldProps) => {
  const shieldRef = useRef<HTMLDivElement>(null);
  const resizeHandlersRef = useRef({
    onResizePointerMove,
    onResizePointerUp,
    onResizePointerCancel,
  });
  resizeHandlersRef.current = {
    onResizePointerMove,
    onResizePointerUp,
    onResizePointerCancel,
  };

  useLayoutEffect(() => {
    const shield = shieldRef.current;
    if (!shield) {
      return undefined;
    }

    const suppressInteraction = (event: Event) => {
      if (event.type === 'pointermove') {
        resizeHandlersRef.current.onResizePointerMove(event as PointerEvent);
      } else if (event.type === 'pointerup') {
        resizeHandlersRef.current.onResizePointerUp(event as PointerEvent);
      } else if (event.type === 'pointercancel') {
        resizeHandlersRef.current.onResizePointerCancel(event as PointerEvent);
      }
      event.preventDefault();
      event.stopPropagation();
    };
    const listenerOptions: AddEventListenerOptions = { passive: false };

    RESIZE_INTERACTION_EVENTS.forEach((eventName) => {
      shield.addEventListener(eventName, suppressInteraction, listenerOptions);
    });

    return () => {
      RESIZE_INTERACTION_EVENTS.forEach((eventName) => {
        shield.removeEventListener(eventName, suppressInteraction, listenerOptions);
      });
    };
  }, []);

  return (
    <div
      ref={shieldRef}
      aria-hidden="true"
      className={styles.resizeInteractionShield}
      data-sidebar-resize-interaction-shield="true"
    />
  );
};

interface SidebarResizeSession {
  pointerId: number;
  startX: number;
  sidebarLeft: number;
  startRenderedWidth: number;
  startedCollapsed: boolean;
  currentPointerWidth: number;
  currentWidth: number;
}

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

  const navigateFromPress = useCallback(async (event: ReactMouseEvent<HTMLButtonElement> | ReactPointerEvent<HTMLButtonElement>) => {
    const button = event.button ?? 0;

    if (event.ctrlKey || event.metaKey || button === 1) {
      event.preventDefault();
      window.open(href, '_blank');
      return true;
    }

    if (button !== 0) {
      return false;
    }

    if (isOnTestCaseEditPage && isTestCaseFormDirty) {
      const confirmed = await confirmAction('Есть несохраненные изменения в тест-кейсе. Покинуть страницу без сохранения?');
      if (!confirmed) {
        return true;
      }
    }

    navigate(href);
    return true;
  }, [href, isOnTestCaseEditPage, isTestCaseFormDirty, navigate]);

  const handlePointerDown = (event: ReactPointerEvent<HTMLButtonElement>) => {
    if (event.pointerType && event.pointerType !== 'mouse') return;
    if (event.button !== 0 && event.button !== 1 && event.button !== undefined) return;
    suppressNextClickRef.current = true;
    void navigateFromPress(event);
  };

  const handlePointerUp = () => clearSuppressedClick();
  const handlePointerCancel = () => {
    suppressNextClickRef.current = false;
  };
  const handleClick = (event: ReactMouseEvent<HTMLButtonElement>) => {
    if (suppressNextClickRef.current) {
      event.preventDefault();
      suppressNextClickRef.current = false;
      return;
    }
    void navigateFromPress(event);
  };
  const handleAuxClick = (event: ReactMouseEvent<HTMLButtonElement>) => {
    if (suppressNextClickRef.current) {
      event.preventDefault();
      suppressNextClickRef.current = false;
      return;
    }
    void navigateFromPress(event);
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
  const triggerToggleFromPress = (event: ReactPointerEvent<HTMLButtonElement>) => {
    if (!isPrimaryMousePointer(event)) return;
    suppressNextClickRef.current = true;
    onToggle();
  };
  const handlePointerUp = (event: ReactPointerEvent<HTMLButtonElement>) => {
    if (event.pointerType === 'mouse') event.currentTarget.blur();
    clearSuppressedClick();
  };
  const handlePointerCancel = () => clearSuppressedClick();
  const handleClick = (event: ReactMouseEvent<HTMLButtonElement>) => {
    if (suppressNextClickRef.current) {
      event.preventDefault();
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
        aria-controls={isOpen ? `${group.id}-items` : undefined}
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
  const expandedWidth = useSidebarStore((state) => state.expandedWidth);
  const setExpandedWidth = useSidebarStore((state) => state.setExpandedWidth);
  const resetExpandedWidth = useSidebarStore((state) => state.resetExpandedWidth);
  const openGroupIds = useSidebarStore((state) => state.openGroupIds);
  const toggleSidebarGroup = useSidebarStore((state) => state.toggleGroup);
  const openSidebarGroups = useSidebarStore((state) => state.openGroups);
  const collapseSidebar = useSidebarStore((state) => state.collapse);
  const expandSidebar = useSidebarStore((state) => state.expand);
  const rootSidebarRef = useRef<HTMLElement>(null);
  const sidebarContentRef = useRef<HTMLDivElement>(null);
  const navScrollRef = useRef<HTMLDivElement>(null);
  const navRef = useRef<HTMLUListElement>(null);
  const resizeSessionRef = useRef<SidebarResizeSession | null>(null);
  const previousCompactViewportRef = useRef<boolean | null>(null);
  const restoreExpandedSidebarRef = useRef(false);
  const [viewportWidth, setViewportWidth] = useState(() => (
    typeof window === 'undefined' ? 1440 : window.innerWidth
  ));
  const [draftSidebarWidth, setDraftSidebarWidth] = useState<number | null>(null);
  const [draftSidebarValue, setDraftSidebarValue] = useState<number | null>(null);
  const isCompactViewport = viewportWidth < 1024;
  const maximumExpandedWidth = isCompactViewport
    ? getCompactRootSidebarMaximumWidth(viewportWidth)
    : getRootSidebarMaximumWidth(viewportWidth);
  const effectiveExpandedWidth = clampRootSidebarWidth(
    expandedWidth,
    maximumExpandedWidth
  );
  const displayedSidebarWidth = draftSidebarValue ?? (isCollapsed ? 0 : effectiveExpandedWidth);
  const resizeIntent = draftSidebarValue === null
    ? (isCollapsed ? 'expand' : 'resize')
    : draftSidebarValue <= ROOT_SIDEBAR_COLLAPSE_THRESHOLD
      ? 'collapse'
      : draftSidebarValue < ROOT_SIDEBAR_MIN_WIDTH
        ? 'snap-back'
        : 'resize';

  useLayoutEffect(() => {
    syncSidebarWidth(effectiveExpandedWidth);
  }, [effectiveExpandedWidth]);

  useLayoutEffect(() => {
    if (draftSidebarWidth === null) {
      document.documentElement.style.removeProperty('--root-sidebar-drag-width');
      return;
    }

    document.documentElement.style.setProperty('--root-sidebar-drag-width', `${draftSidebarWidth}px`);
  }, [draftSidebarWidth]);

  useLayoutEffect(() => {
    const handleWindowResize = () => setViewportWidth(window.innerWidth);
    window.addEventListener('resize', handleWindowResize);
    return () => window.removeEventListener('resize', handleWindowResize);
  }, []);

  useLayoutEffect(() => {
    const wasCompactViewport = previousCompactViewportRef.current;
    const enteredCompactViewport = isCompactViewport && wasCompactViewport !== true;
    const leftCompactViewport = !isCompactViewport && wasCompactViewport === true;
    previousCompactViewportRef.current = isCompactViewport;

    if (enteredCompactViewport) {
      restoreExpandedSidebarRef.current = !isCollapsed;
      collapseSidebar();
      return;
    }

    if (leftCompactViewport) {
      if (restoreExpandedSidebarRef.current) {
        expandSidebar();
      }
      restoreExpandedSidebarRef.current = false;
    }
  }, [collapseSidebar, expandSidebar, isCollapsed, isCompactViewport]);

  useLayoutEffect(() => () => {
    document.documentElement.classList.remove('sidebar-resizing');
    document.documentElement.style.removeProperty('--root-sidebar-drag-width');
  }, []);

  const focusSidebarToggle = useCallback(() => {
    window.requestAnimationFrame(() => {
      rootSidebarRef.current
        ?.querySelector<HTMLButtonElement>('[aria-label="Развернуть панель"]')
        ?.focus();
    });
  }, []);

  const closeCompactSidebar = useCallback(() => {
    collapseSidebar();
    focusSidebarToggle();
  }, [collapseSidebar, focusSidebarToggle]);

  useLayoutEffect(() => {
    if (!isCompactViewport || isCollapsed) {
      return undefined;
    }

    const handleEscape = (event: KeyboardEvent) => {
      if (event.key !== 'Escape') return;
      event.preventDefault();
      closeCompactSidebar();
    };
    document.addEventListener('keydown', handleEscape);
    return () => document.removeEventListener('keydown', handleEscape);
  }, [closeCompactSidebar, isCollapsed, isCompactViewport]);

  const navItems: NavEntry[] = useMemo(() => [
    { href: '/chat', label: 'Чаты', icon: <MessageSquare size={20} /> },
    { href: '/knowledge', label: 'База знаний', icon: <BookOpen size={20} /> },
    { href: '/tms', label: 'Тестирование', icon: <ClipboardCheck size={20} /> },
    { href: '/issues', label: 'Задачи', icon: <ListTodo size={20} /> },
    { href: '/data-tools', label: 'Инструменты данных', icon: <Database size={20} /> },
    { href: '/schedule', label: 'Расписание', icon: <Clock size={20} /> },
    { href: '/models', label: 'Модели', icon: <Brain size={20} /> },
    { href: '/design-system', label: 'Дизайн-система', icon: <Palette size={20} /> },
    {
      id: 'metrics',
      label: 'Метрики',
      icon: <BarChart3 size={20} />,
      children: [
        { href: '/agentops/metrics-hub', label: 'Центр метрик', icon: <BarChart3 size={18} /> },
        { href: '/agentops/observability', label: 'Стоимость и скорость', icon: <Activity size={18} /> },
        { href: '/agentops/evaluation-models', label: 'Политики оценки', icon: <ShieldCheck size={18} /> },
        { href: '/agentops/domains-profiles', label: 'Домены и профили', icon: <Table2 size={18} /> },
        { href: '/agentops/formula-lab', label: 'Формулы и нормализация', icon: <FlaskConical size={18} /> },
        { href: '/agentops/ab-experiments', label: 'A/B-эксперименты', icon: <GitCompare size={18} /> },
        { href: '/agentops/metric-catalog', label: 'Каталог', icon: <Library size={18} /> },
        { href: '/agentops/raw-signals', label: 'Сигналы', icon: <DatabaseZap size={18} /> },
        { href: '/agentops/signal-coverage-matrix', label: 'Покрытие сигналов', icon: <Table2 size={18} /> },
        { href: '/agentops/evaluation-alerts', label: 'Оповещения', icon: <AlertTriangle size={18} /> },
        { href: '/agentops/trends-drift', label: 'Тренды и аномалии', icon: <TrendingDown size={18} /> },
        { href: '/agentops/source-health', label: 'Качество данных', icon: <DatabaseZap size={18} /> },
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
        { href: '/ai-agent-testing/push-quality', label: 'Аудит push-контента', icon: <ClipboardCheck size={18} /> },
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
    ...(canViewUsers || canViewRoles ? [{
      id: 'administration',
      label: 'Управление',
      icon: <SlidersHorizontal size={20} />,
      children: [
        ...(canViewUsers ? [{ href: '/users', label: 'Пользователи', icon: <Users size={18} /> }] : []),
        ...(canViewRoles ? [{ href: '/access', label: 'Права и роли', icon: <ShieldCheck size={18} /> }] : []),
      ],
    }] : []),
    ...(canViewAudit ? [{ href: '/audit', label: 'Аудит', icon: <ScrollText size={20} /> }] : []),
    { href: '/projects', label: 'Проекты', icon: <FolderKanban size={20} /> },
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

  const handleResizePointerDown = (event: ReactPointerEvent<HTMLDivElement>) => {
    if (event.button !== 0 && event.button !== undefined) {
      return;
    }

    if (event.detail >= 2) {
      event.preventDefault();
      handleResizeReset();
      return;
    }

    event.preventDefault();
    const rootSidebarRect = rootSidebarRef.current?.getBoundingClientRect();
    const sidebarContentRect = sidebarContentRef.current?.getBoundingClientRect();
    const expandedContentIsVisible = !isCollapsed && (sidebarContentRect?.width ?? 0) > 0;
    const renderedSidebarRect = expandedContentIsVisible ? sidebarContentRect : rootSidebarRect;
    const measuredWidth = renderedSidebarRect?.width ?? 0;
    const startRenderedWidth = measuredWidth > 0
      ? measuredWidth
      : (isCollapsed ? 0 : effectiveExpandedWidth);

    resizeSessionRef.current = {
      pointerId: event.pointerId,
      startX: event.clientX,
      sidebarLeft: renderedSidebarRect?.left ?? 0,
      startRenderedWidth,
      startedCollapsed: isCollapsed,
      currentPointerWidth: isCollapsed ? 0 : startRenderedWidth,
      currentWidth: isCollapsed ? 0 : startRenderedWidth,
    };
    setDraftSidebarWidth(startRenderedWidth);
    setDraftSidebarValue(isCollapsed ? 0 : startRenderedWidth);
    document.documentElement.classList.add('sidebar-resizing');
    event.currentTarget.setPointerCapture?.(event.pointerId);
  };

  const finishResizeSession = (
    pointerId: number,
    cancelled: boolean,
    captureTarget?: HTMLDivElement | null
  ) => {
    const session = resizeSessionRef.current;
    if (!session || session.pointerId !== pointerId) {
      return;
    }

    resizeSessionRef.current = null;
    if (captureTarget?.hasPointerCapture?.(pointerId)) {
      captureTarget.releasePointerCapture?.(pointerId);
    }
    const shouldCollapse = session.currentPointerWidth <= ROOT_SIDEBAR_COLLAPSE_THRESHOLD;
    const shouldSnapBack = session.currentWidth < ROOT_SIDEBAR_MIN_WIDTH && !shouldCollapse;

    if (cancelled) {
      if (session.startedCollapsed) {
        collapseSidebar();
      } else {
        expandSidebar();
      }
    } else if (shouldCollapse) {
      collapseSidebar();
    } else if (shouldSnapBack) {
      expandSidebar();
      setExpandedWidth(ROOT_SIDEBAR_MIN_WIDTH);
    } else {
      expandSidebar();
      setExpandedWidth(session.currentWidth);
    }

    document.documentElement.classList.remove('sidebar-resizing');
    setDraftSidebarWidth(null);
    setDraftSidebarValue(null);
  };

  const updateResizeSession = (
    pointerId: number,
    clientX: number,
    buttons: number,
    captureTarget?: HTMLDivElement | null
  ) => {
    const session = resizeSessionRef.current;
    if (!session || session.pointerId !== pointerId) {
      return;
    }

    if (buttons === 0) {
      finishResizeSession(pointerId, false, captureTarget);
      return;
    }

    const pointerWidth = Math.max(
      0,
      Math.min(maximumExpandedWidth, clientX - session.sidebarLeft)
    );
    const remainsCollapsed = session.startedCollapsed
      && clientX - session.startX <= ROOT_SIDEBAR_COLLAPSE_THRESHOLD;
    const nextPointerWidth = remainsCollapsed ? 0 : pointerWidth;
    const nextWidth = getRootSidebarDragWidth(nextPointerWidth, maximumExpandedWidth);

    session.currentPointerWidth = nextPointerWidth;
    session.currentWidth = nextWidth;
    setDraftSidebarWidth(remainsCollapsed ? session.startRenderedWidth : nextWidth);
    setDraftSidebarValue(nextWidth);

    if (nextWidth === 0) {
      collapseSidebar();
    } else {
      expandSidebar();
    }
  };

  const handleResizePointerMove = (event: ReactPointerEvent<HTMLDivElement>) => {
    updateResizeSession(
      event.pointerId,
      event.clientX,
      event.buttons,
      event.currentTarget
    );
  };

  const finishResize = (event: ReactPointerEvent<HTMLDivElement>, cancelled: boolean) => {
    finishResizeSession(event.pointerId, cancelled, event.currentTarget);
  };

  const handleResizeKeyDown = (event: ReactKeyboardEvent<HTMLDivElement>) => {
    if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) {
      return;
    }

    event.preventDefault();

    if (event.key === 'Home') {
      collapseSidebar();
      return;
    }

    if (event.key === 'End') {
      expandSidebar();
      setExpandedWidth(maximumExpandedWidth);
      return;
    }

    if (isCollapsed) {
      if (event.key === 'ArrowRight') {
        expandSidebar();
      }
      return;
    }

    if (event.key === 'ArrowLeft' && effectiveExpandedWidth <= ROOT_SIDEBAR_MIN_WIDTH) {
      collapseSidebar();
      return;
    }

    const nextWidth = event.key === 'ArrowLeft'
      ? effectiveExpandedWidth - ROOT_SIDEBAR_KEYBOARD_STEP
      : effectiveExpandedWidth + ROOT_SIDEBAR_KEYBOARD_STEP;
    setExpandedWidth(clampRootSidebarWidth(nextWidth, maximumExpandedWidth));
  };

  const handleResizeReset = () => {
    const shouldCollapse = !isCollapsed && effectiveExpandedWidth === ROOT_SIDEBAR_DEFAULT_WIDTH;
    resizeSessionRef.current = null;
    setDraftSidebarWidth(null);
    setDraftSidebarValue(null);
    document.documentElement.classList.remove('sidebar-resizing');

    if (shouldCollapse) {
      collapseSidebar();
      return;
    }

    expandSidebar();
    resetExpandedWidth();
  };

  return (
    <aside
      ref={rootSidebarRef}
      className={styles.rootSidebar}
      role={isCompactViewport && !isCollapsed ? 'dialog' : undefined}
      aria-modal={isCompactViewport && !isCollapsed ? true : undefined}
      aria-label={isCompactViewport && !isCollapsed ? 'Главное меню' : undefined}
    >
      {isCompactViewport && !isCollapsed && (
        <button
          type="button"
          className={styles.compactBackdrop}
          aria-label="Закрыть главное меню"
          onClick={closeCompactSidebar}
        />
      )}
      {draftSidebarValue !== null && typeof document !== 'undefined'
        ? createPortal(
          <ResizeInteractionShield
            onResizePointerMove={(event) => {
              updateResizeSession(event.pointerId, event.clientX, event.buttons);
            }}
            onResizePointerUp={(event) => {
              finishResizeSession(event.pointerId, false);
            }}
            onResizePointerCancel={(event) => {
              finishResizeSession(event.pointerId, true);
            }}
          />,
          document.body
        )
        : null}
      <div ref={sidebarContentRef} className={styles.sidebarContent} data-root-sidebar-content="true">
        <SidebarHeader />
        <nav
          aria-label="Основная навигация"
          className={styles.nav}
        >
          <div className={styles.navScrollRoot} data-docs-sidebar-scroll-root="true">
            <ScrollOverlay
              ref={navScrollRef}
              className={styles.navScroll}
              hidden={isCollapsed}
              hideHorizontalScrollbar
              hideScrollbarsWhenIdle
              scrollRight={false}
              verticalOverlayScope="parent"
              verticalScrollbarVariant="sidebar-overlay"
              data-docs-sidebar-scroll-viewport="true"
              data-sidebar-scroll-behavior="elevenlabs-overlay"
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
          </div>
        </nav>
        <div className={styles.sidebarFooter}>
          <UserMenu />
        </div>
      </div>
      <div
        className={styles.resizeHandle}
        role="separator"
        aria-label="Изменить ширину главного меню"
        aria-orientation="vertical"
        aria-valuemin={0}
        aria-valuemax={maximumExpandedWidth}
        aria-valuenow={displayedSidebarWidth}
        aria-valuetext={resizeIntent === 'collapse'
          ? 'Отпустите, чтобы свернуть меню'
          : resizeIntent === 'snap-back'
            ? 'Ширина слишком мала — меню вернётся назад'
            : isCollapsed
              ? 'Меню свёрнуто'
              : `${displayedSidebarWidth} пикселей`}
        tabIndex={0}
        title="Перетащите для изменения ширины или сворачивания. Стрелки — изменить, Home — свернуть, End — раскрыть полностью, двойной клик — сбросить ширину или свернуть"
        onPointerDown={handleResizePointerDown}
        onPointerMove={handleResizePointerMove}
        onPointerUp={(event) => finishResize(event, false)}
        onPointerCancel={(event) => finishResize(event, true)}
        onKeyDown={handleResizeKeyDown}
        onDoubleClick={handleResizeReset}
        data-resize-intent={resizeIntent}
        data-sidebar-resize-handle="true"
      />
    </aside>
  );
};
