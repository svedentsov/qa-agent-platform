import { create } from 'zustand';
import { persist } from 'zustand/middleware';
import { cspClassName } from '../security/cspDynamicStyles';

interface SidebarState {
    isCollapsed: boolean;
    expandedWidth: number;
    openGroupIds: string[];
    toggle: () => void;
    collapse: () => void;
    expand: () => void;
    setExpandedWidth: (width: number) => void;
    resetExpandedWidth: () => void;
    toggleGroup: (groupId: string) => void;
    openGroups: (groupIds: string[]) => void;
    setOpenGroups: (groupIds: string[]) => void;
}

const SIDEBAR_STORAGE_KEY = 'sidebar-state';
const INITIAL_SIDEBAR_TRANSITION_LOCK_MS = 1000;

export const ROOT_SIDEBAR_DEFAULT_WIDTH = 240;
export const ROOT_SIDEBAR_MIN_WIDTH = 240;
export const ROOT_SIDEBAR_MAX_WIDTH = 480;
export const ROOT_SIDEBAR_MIN_CONTENT_WIDTH = 420;
export const ROOT_SIDEBAR_COMPACT_VIEWPORT_GUTTER = 48;
export const ROOT_SIDEBAR_KEYBOARD_STEP = 16;
export const ROOT_SIDEBAR_COLLAPSE_THRESHOLD = 30;
export const ROOT_SIDEBAR_ELASTICITY = 0.9;

export const getRootSidebarDragWidth = (
    pointerWidth: number,
    maximum = ROOT_SIDEBAR_MAX_WIDTH
): number => {
    const safeMaximum = Math.max(ROOT_SIDEBAR_MIN_WIDTH, maximum);
    const clampedPointerWidth = Math.max(
        0,
        Math.min(safeMaximum, Number.isFinite(pointerWidth) ? pointerWidth : 0)
    );

    if (clampedPointerWidth <= ROOT_SIDEBAR_COLLAPSE_THRESHOLD) {
        return 0;
    }

    if (clampedPointerWidth <= ROOT_SIDEBAR_MIN_WIDTH) {
        return clampedPointerWidth
            + (ROOT_SIDEBAR_MIN_WIDTH - clampedPointerWidth) * ROOT_SIDEBAR_ELASTICITY;
    }

    return clampedPointerWidth;
};

let initialSidebarTransitionReleaseId: number | null = null;
let sidebarWidthClassName = '';

export const clampRootSidebarWidth = (
    width: number,
    maximum = ROOT_SIDEBAR_MAX_WIDTH
): number => {
    const safeMaximum = Math.max(ROOT_SIDEBAR_MIN_WIDTH, Math.min(ROOT_SIDEBAR_MAX_WIDTH, maximum));
    const normalizedWidth = Number.isFinite(width) ? Math.round(width) : ROOT_SIDEBAR_DEFAULT_WIDTH;
    return Math.max(ROOT_SIDEBAR_MIN_WIDTH, Math.min(safeMaximum, normalizedWidth));
};

export const getRootSidebarMaximumWidth = (viewportWidth: number): number => (
    Math.max(
        ROOT_SIDEBAR_MIN_WIDTH,
        Math.min(ROOT_SIDEBAR_MAX_WIDTH, viewportWidth - ROOT_SIDEBAR_MIN_CONTENT_WIDTH)
    )
);

export const getCompactRootSidebarMaximumWidth = (viewportWidth: number): number => (
    Math.max(
        ROOT_SIDEBAR_MIN_WIDTH,
        Math.min(ROOT_SIDEBAR_MAX_WIDTH, viewportWidth - ROOT_SIDEBAR_COMPACT_VIEWPORT_GUTTER)
    )
);

const getInitialSidebarPreferences = (): Pick<SidebarState, 'isCollapsed' | 'expandedWidth'> => {
    if (typeof window === 'undefined') {
        return {
            isCollapsed: false,
            expandedWidth: ROOT_SIDEBAR_DEFAULT_WIDTH,
        };
    }

    try {
        const rawState = window.localStorage.getItem(SIDEBAR_STORAGE_KEY);
        if (!rawState) {
            return {
                isCollapsed: false,
                expandedWidth: ROOT_SIDEBAR_DEFAULT_WIDTH,
            };
        }

        const parsedState = JSON.parse(rawState) as {
            state?: { isCollapsed?: unknown; expandedWidth?: unknown };
        };
        return {
            isCollapsed: parsedState.state?.isCollapsed === true,
            expandedWidth: clampRootSidebarWidth(
                typeof parsedState.state?.expandedWidth === 'number'
                    ? parsedState.state.expandedWidth
                    : ROOT_SIDEBAR_DEFAULT_WIDTH
            ),
        };
    } catch {
        return {
            isCollapsed: false,
            expandedWidth: ROOT_SIDEBAR_DEFAULT_WIDTH,
        };
    }
};

const initialSidebarPreferences = getInitialSidebarPreferences();

export const useSidebarStore = create<SidebarState>()(
    persist(
        (set) => ({
            isCollapsed: initialSidebarPreferences.isCollapsed,
            expandedWidth: initialSidebarPreferences.expandedWidth,
            openGroupIds: [],
            toggle: () => set((state) => ({ isCollapsed: !state.isCollapsed })),
            collapse: () => set({ isCollapsed: true }),
            expand: () => set({ isCollapsed: false }),
            setExpandedWidth: (width) => set({
                expandedWidth: clampRootSidebarWidth(width),
            }),
            resetExpandedWidth: () => set({
                expandedWidth: ROOT_SIDEBAR_DEFAULT_WIDTH,
            }),
            toggleGroup: (groupId) => set((state) => ({
                openGroupIds: state.openGroupIds.includes(groupId)
                    ? state.openGroupIds.filter((id) => id !== groupId)
                    : [...state.openGroupIds, groupId],
            })),
            openGroups: (groupIds) => set((state) => {
                const next = Array.from(new Set([...state.openGroupIds, ...groupIds]));
                return { openGroupIds: next };
            }),
            setOpenGroups: (groupIds) => set({
                openGroupIds: Array.from(new Set(groupIds)),
            }),
        }),
        {
            name: SIDEBAR_STORAGE_KEY,
            merge: (persistedState, currentState) => {
                const persisted = persistedState as Partial<SidebarState> | undefined;
                return {
                    ...currentState,
                    ...persisted,
                    isCollapsed: persisted?.isCollapsed === true,
                    expandedWidth: clampRootSidebarWidth(
                        typeof persisted?.expandedWidth === 'number'
                            ? persisted.expandedWidth
                            : currentState.expandedWidth
                    ),
                    openGroupIds: currentState.openGroupIds,
                };
            },
            partialize: (state) => ({
                isCollapsed: state.isCollapsed,
                expandedWidth: state.expandedWidth,
            }),
        }
    )
);

// Функция для синхронизации CSS-класса на html элементе
export const syncSidebarWidth = (expandedWidth: number) => {
    const nextClassName = cspClassName({
        '--root-sidebar-expanded-width': `${clampRootSidebarWidth(expandedWidth)}px`,
    });
    if (sidebarWidthClassName && sidebarWidthClassName !== nextClassName) {
        document.documentElement.classList.remove(sidebarWidthClassName);
    }
    document.documentElement.classList.add(nextClassName);
    sidebarWidthClassName = nextClassName;
};

export const syncSidebarClass = (isCollapsed: boolean) => {
    if (isCollapsed) {
        document.documentElement.classList.add('sidebar-collapsed');
        if (document.documentElement.classList.contains('sidebar-initial-collapsed')) {
            if (initialSidebarTransitionReleaseId !== null) {
                window.clearTimeout(initialSidebarTransitionReleaseId);
            }
            initialSidebarTransitionReleaseId = window.setTimeout(() => {
                document.documentElement.classList.remove('sidebar-initial-collapsed');
                initialSidebarTransitionReleaseId = null;
            }, INITIAL_SIDEBAR_TRANSITION_LOCK_MS);
        }
    } else {
        document.documentElement.classList.remove('sidebar-collapsed');
        if (initialSidebarTransitionReleaseId !== null) {
            window.clearTimeout(initialSidebarTransitionReleaseId);
            initialSidebarTransitionReleaseId = null;
        }
        document.documentElement.classList.remove('sidebar-initial-collapsed');
    }
};
