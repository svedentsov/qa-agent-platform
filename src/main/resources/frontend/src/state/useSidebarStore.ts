import { create } from 'zustand';
import { persist } from 'zustand/middleware';

interface SidebarState {
    isCollapsed: boolean;
    openGroupIds: string[];
    toggle: () => void;
    collapse: () => void;
    expand: () => void;
    toggleGroup: (groupId: string) => void;
    openGroups: (groupIds: string[]) => void;
}

const SIDEBAR_STORAGE_KEY = 'sidebar-state';
const INITIAL_SIDEBAR_TRANSITION_LOCK_MS = 1000;

let initialSidebarTransitionReleaseId: number | null = null;

const getInitialSidebarCollapsed = (): boolean => {
    if (typeof window === 'undefined') {
        return false;
    }

    try {
        const rawState = window.localStorage.getItem(SIDEBAR_STORAGE_KEY);
        if (!rawState) {
            return false;
        }

        const parsedState = JSON.parse(rawState) as { state?: { isCollapsed?: unknown } };
        return parsedState.state?.isCollapsed === true;
    } catch {
        return false;
    }
};

export const useSidebarStore = create<SidebarState>()(
    persist(
        (set) => ({
            isCollapsed: getInitialSidebarCollapsed(),
            openGroupIds: [],
            toggle: () => set((state) => ({ isCollapsed: !state.isCollapsed })),
            collapse: () => set({ isCollapsed: true }),
            expand: () => set({ isCollapsed: false }),
            toggleGroup: (groupId) => set((state) => ({
                openGroupIds: state.openGroupIds.includes(groupId)
                    ? state.openGroupIds.filter((id) => id !== groupId)
                    : [...state.openGroupIds, groupId],
            })),
            openGroups: (groupIds) => set((state) => {
                const next = Array.from(new Set([...state.openGroupIds, ...groupIds]));
                return { openGroupIds: next };
            }),
        }),
        {
            name: SIDEBAR_STORAGE_KEY,
        }
    )
);

// Функция для синхронизации CSS-класса на html элементе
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
