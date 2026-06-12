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

export const useSidebarStore = create<SidebarState>()(
    persist(
        (set) => ({
            isCollapsed: false,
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
            name: 'sidebar-state',
        }
    )
);

// Функция для синхронизации CSS-класса на html элементе
export const syncSidebarClass = (isCollapsed: boolean) => {
    if (isCollapsed) {
        document.documentElement.classList.add('sidebar-collapsed');
    } else {
        document.documentElement.classList.remove('sidebar-collapsed');
    }
};
